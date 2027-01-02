package org.academy.internal.common.entitycontrol;

import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.server.entity.VitalSuppressionService;
import org.academy.mixin.common.LivingHealthDataAccessor;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Supplier;

/**
 * Two-stage storage resolver for entities that override {@code LivingEntity#getHealth()}:
 * <ol>
 *   <li>Static {@link ClassReader} bytecode extraction (once per class via {@code ClassValue})
 *       collecting candidate fields / {@link EntityDataAccessor} slots / 1-hop holder fields
 *       reached from {@code getHealth()F} (depth &le; 3);</li>
 *   <li>Runtime bidirectional reversible affine calibration ({@code H(x) = clamp(a * x + b)})
 *       that uniformly handles positive direct fields, inverse accumulation ({@code maxHealth - damageTaken}),
 *       sign-inverted storage ({@code -negHp}), scaled/offset storage, and negative-to-zero lethal boundaries.</li>
 * </ol>
 */
final class HealthGetterStorage {
    private static final String ENTITY_DATA = "Lnet/minecraft/network/syncher/SynchedEntityData;";
    private static final String ACCESSOR = "Lnet/minecraft/network/syncher/EntityDataAccessor;";
    private static final String STRING = "Ljava/lang/String;";
    private static final int MAX_CALL_DEPTH = 3;
    private static final float EPSILON = 0.05f;
    private static final double MIN_SLOPE = 1.0e-4;
    private static final Shape UNKNOWN = new Shape(false, null, List.of());

    private static final Set<String> IGNORED_VANILLA_FIELDS = Set.of(
            "tickCount", "invulnerableTime", "hurtTime", "hurtDuration", "deathTime",
            "id", "age", "fallDistance", "noActionTime", "lastHurt", "lastHurtByMobTimestamp",
            "lastHurtMobTimestamp", "yRot", "xRot", "yBodyRot", "yHeadRot"
    );

    private static final Map<Object, CalibratedSlot> CALIBRATED_CACHE =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final ClassValue<List<MirrorStringAccessor>> MIRROR_STRING_CACHE = new ClassValue<>() {
        @Override
        protected List<MirrorStringAccessor> computeValue(Class<?> type) {
            return collectMirrorStringAccessors(type);
        }
    };
    private static final ClassValue<Shape> SHAPE_CACHE = new ClassValue<>() {
        @Override
        protected Shape computeValue(Class<?> type) {
            return resolveUncached(type);
        }
    };

    private HealthGetterStorage() {}

    static Shape resolve(Class<?> type) {
        return SHAPE_CACHE.get(type);
    }

    private static Shape resolveUncached(Class<?> type) {
        try {
            var owner = type.getMethod("getHealth").getDeclaringClass();
            return owner == LivingEntity.class ? UNKNOWN : inspect(owner);
        } catch (IOException | ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return UNKNOWN;
        }
    }

    static Shape inspectClassForTest(Class<?> owner) {
        try {
            return inspect(owner);
        } catch (IOException | ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return UNKNOWN;
        }
    }

    static void clearCalibrated(Object entity) {
        if (entity != null) CALIBRATED_CACHE.remove(entity);
    }

    static boolean writeCalibrated(LivingEntity entity, float targetHealth) {
        if (entity == null || !Float.isFinite(targetHealth) || targetHealth < 0.0f) return false;
        Shape shape = resolve(entity.getClass());
        if (!shape.hasCandidates()) return false;
        return VitalSuppressionService.rawRead(entity, () -> {
            Float before = safeReadHealth(entity::getHealth);
            boolean wrote = writeCalibratedInternal(entity, shape.candidates(), entity::getHealth, targetHealth);
            if (wrote && before != null && Float.isFinite(before)) {
                Float after = safeReadHealth(entity::getHealth);
                float synced = after != null && Float.isFinite(after) ? after : targetHealth;
                syncMirrorStringAccessors(entity, before, synced);
            }
            return wrote;
        });
    }

    /** Package-private test entry point for pure-JVM unit tests without a live Minecraft server. */
    static boolean writeCalibratedForTest(Object entity, Class<?> ownerClass,
                                          Supplier<Float> healthReader, float targetHealth) {
        if (entity == null || ownerClass == null || healthReader == null
                || !Float.isFinite(targetHealth) || targetHealth < 0.0f) return false;
        Shape shape = inspectClassForTest(ownerClass);
        if (!shape.hasCandidates()) return false;
        return writeCalibratedInternal(entity, shape.candidates(), healthReader, targetHealth);
    }

    private static boolean writeCalibratedInternal(Object entity, List<CandidateSlot> candidates,
                                                   Supplier<Float> healthReader, float targetHealth) {
        CalibratedSlot cached = CALIBRATED_CACHE.get(entity);
        if (cached != null) {
            if (applyCalibrated(entity, cached, healthReader, targetHealth)) {
                return true;
            }
            CALIBRATED_CACHE.remove(entity);
        }
        Float baselineObj = safeReadHealth(healthReader);
        if (baselineObj == null || !Float.isFinite(baselineObj)) return false;
        float baseline = baselineObj;

        for (CandidateSlot candidate : candidates) {
            CalibratedSlot calibrated = calibrate(entity, candidate, healthReader, baseline);
            if (calibrated == null) continue;
            if (applyCalibrated(entity, calibrated, healthReader, targetHealth)) {
                CALIBRATED_CACHE.put(entity, calibrated);
                return true;
            }
        }
        return false;
    }

    private static @Nullable CalibratedSlot calibrate(Object entity, CandidateSlot slot,
                                                      Supplier<Float> healthReader, float h0) {
        double x0 = slot.readDouble(entity);
        if (!Double.isFinite(x0)) return null;

        double ulpFloor = Math.max(Math.ulp(Math.abs(h0)), Math.ulp((float) Math.abs(x0))) * 4.0;
        double baseStep = slot.isIntegral()
                ? Math.max(1.0, Math.rint(Math.max(ulpFloor, Math.min(4.0, Math.abs(x0) * 0.05))))
                : Math.max(0.25, Math.max(ulpFloor, Math.min(4.0, Math.abs(x0) * 0.05)));

        for (double step : buildProbeSteps(slot, x0, h0, baseStep)) {
            if (!Double.isFinite(step) || step <= 0.0) continue;
            CalibratedSlot calibrated = tryCalibrateStep(entity, slot, healthReader, x0, h0, step);
            if (calibrated != null) return calibrated;
        }
        return null;
    }

    private static double[] buildProbeSteps(CandidateSlot slot, double x0, float h0, double baseStep) {
        double largeStep = Math.max(baseStep * 16.0, Math.abs(h0) * 1.0e-4);
        if (slot.isIntegral()) {
            largeStep = Math.max(baseStep + 1.0, Math.rint(largeStep));
            return new double[]{baseStep, largeStep};
        }
        if (baseStep > 0.25) {
            double smallStep = Math.max(1.0e-3, Math.min(0.25, Math.abs(x0) * 0.01));
            return new double[]{baseStep, largeStep, smallStep};
        }
        return new double[]{baseStep, largeStep};
    }

    private static @Nullable CalibratedSlot tryCalibrateStep(Object entity, CandidateSlot slot,
                                                             Supplier<Float> healthReader,
                                                             double x0, float h0, double step) {
        Double slope = probeDirection(entity, slot, healthReader, x0, h0, step);
        double usedDelta = step;
        if (slope == null) {
            slope = probeDirection(entity, slot, healthReader, x0, h0, -step);
            usedDelta = -step;
        }
        if (slope == null || !Double.isFinite(slope) || Math.abs(slope) < MIN_SLOPE) {
            return null;
        }

        double secondDelta = usedDelta * 2.0;
        if (!verifySecondPoint(entity, slot, healthReader, x0, h0, slope, secondDelta)) {
            double halfDelta = slot.isIntegral() ? usedDelta * 3.0 : usedDelta * 0.5;
            if (!verifySecondPoint(entity, slot, healthReader, x0, h0, slope, halfDelta)) {
                return null;
            }
        }
        return new CalibratedSlot(slot, slope);
    }

    private static @Nullable Double probeDirection(Object entity, CandidateSlot slot,
                                                   Supplier<Float> healthReader,
                                                   double x0, float h0, double delta) {
        double x1 = x0 + delta;
        if (!slot.writeDouble(entity, x1)) return null;
        try {
            Float h1 = safeReadHealth(healthReader);
            if (!slot.writeDouble(entity, x0)) return null;
            Float restored = safeReadHealth(healthReader);
            if (h1 == null || restored == null || !Float.isFinite(h1) || !Float.isFinite(restored)) return null;
            double restoreTol = Math.max(EPSILON, Math.ulp(Math.abs(h0)) * 2.0);
            if (Math.abs(restored - h0) > restoreTol) return null;
            double dh = h1 - h0;
            if (Math.abs(dh) <= 1.0e-4) return null;
            return dh / delta;
        } catch (Throwable ignored) {
            slot.writeDouble(entity, x0);
            return null;
        }
    }

    private static boolean verifySecondPoint(Object entity, CandidateSlot slot,
                                             Supplier<Float> healthReader,
                                             double x0, float h0, double slope, double delta) {
        double x2 = x0 + delta;
        double predicted = h0 + slope * delta;
        if (predicted <= EPSILON) return false;
        if (!slot.writeDouble(entity, x2)) return false;
        try {
            Float h2 = safeReadHealth(healthReader);
            slot.writeDouble(entity, x0);
            if (h2 == null || !Float.isFinite(h2)) return false;
            double expectedDiff = Math.abs(h2 - predicted);
            double ulpTol = Math.ulp(Math.max(Math.abs(h0), Math.abs(h2))) * 2.0;
            double tol = Math.max(0.05, Math.max(Math.abs(h2 - h0) * 0.05, ulpTol));
            return expectedDiff <= tol;
        } catch (Throwable ignored) {
            slot.writeDouble(entity, x0);
            return false;
        }
    }

    private static boolean applyCalibrated(Object entity, CalibratedSlot calibrated,
                                           Supplier<Float> healthReader, float targetHealth) {
        double xCur = calibrated.slot.readDouble(entity);
        Float hCurObj = safeReadHealth(healthReader);
        if (!Double.isFinite(xCur) || hCurObj == null || !Float.isFinite(hCurObj)) return false;
        float hCur = hCurObj;

        double desiredX = xCur + (targetHealth - hCur) / calibrated.slope;
        if (!Double.isFinite(desiredX)) return false;
        if (calibrated.slot.isIntegral()) {
            desiredX = calibrated.slope > 0 ? Math.floor(desiredX) : Math.ceil(desiredX);
        }
        if (!calibrated.slot.writeDouble(entity, desiredX)) return false;

        Float observed = safeReadHealth(healthReader);
        if (observed != null && Float.isFinite(observed) && matchesHealth(observed, targetHealth)) {
            return true;
        }

        // Negative-to-zero / strict-negative lethal boundary handling (e.g. hp < 0 ? 0 : hp):
        // when targeting lethal (<= 0) and observed is still > 0, push past zero along -sign(slope).
        if (targetHealth <= EPSILON) {
            double dir = calibrated.slope > 0 ? -1.0 : 1.0;
            double margin = Math.max(1.0, Math.abs(xCur) * 0.01);
            double pushedX = desiredX + dir * margin;
            if (calibrated.slot.writeDouble(entity, pushedX)) {
                Float afterPush = safeReadHealth(healthReader);
                if (afterPush != null && Float.isFinite(afterPush) && afterPush <= EPSILON) {
                    return true;
                }
            }
        }

        // Rollback on post-write coherence mismatch (e.g. boss switched phase and swapped storage).
        calibrated.slot.writeDouble(entity, xCur);
        return false;
    }

    private static boolean matchesHealth(float actual, float expected) {
        float ulpTol = Math.ulp(Math.max(Math.abs(actual), Math.abs(expected))) * 2.0f;
        float tol = Math.max(EPSILON, Math.max(Math.abs(expected) * 0.01f, ulpTol));
        return Math.abs(actual - expected) <= tol;
    }

    private static @Nullable Float safeReadHealth(Supplier<Float> reader) {
        try {
            return reader.get();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Shape inspect(Class<?> owner) throws IOException, ReflectiveOperationException {
        Map<String, ClassNode> classNodes = new HashMap<>();
        ClassNode rootNode = loadClassNode(owner, classNodes);
        if (rootNode == null) return UNKNOWN;

        var code = instructions(rootNode, "getHealth", "()F");
        if (code.size() == 2 && constantFloat(code.getFirst()) && code.getLast().getOpcode() == Opcodes.FRETURN) {
            return new Shape(true, null, List.of());
        }

        StringSlot legacyStringSlot = detectLegacyStringSlot(owner, rootNode, code);
        List<CandidateSlot> candidates = extractCandidates(owner, rootNode, classNodes);
        if (legacyStringSlot != null) {
            // Keep legacy string slot at the front of candidates as well.
            boolean alreadyPresent = false;
            for (var c : candidates) {
                if (c instanceof StringCandidate sc && sc.slot.field.equals(legacyStringSlot.field)) {
                    alreadyPresent = true;
                    break;
                }
            }
            if (!alreadyPresent) {
                var merged = new ArrayList<CandidateSlot>(candidates.size() + 1);
                merged.add(new StringCandidate(legacyStringSlot));
                merged.addAll(candidates);
                candidates = List.copyOf(merged);
            }
        }
        return new Shape(false, legacyStringSlot, candidates);
    }

    private static List<CandidateSlot> extractCandidates(Class<?> owner, ClassNode rootNode,
                                                         Map<String, ClassNode> classNodes) {
        Map<String, CandidateSlot> found = new LinkedHashMap<>();
        Set<String> visitedMethods = new HashSet<>();
        record WorkItem(Class<?> hostClass, ClassNode node, String methodName, String methodDesc, int depth) {}
        ArrayDeque<WorkItem> queue = new ArrayDeque<>();
        queue.add(new WorkItem(owner, rootNode, "getHealth", "()F", 0));

        while (!queue.isEmpty()) {
            WorkItem item = queue.poll();
            String visitKey = item.node.name + "#" + item.methodName + item.methodDesc;
            if (!visitedMethods.add(visitKey)) continue;
            MethodNode method = findMethodNode(item.node, item.methodName, item.methodDesc);
            if (method == null) continue;

            AbstractInsnNode[] insns = method.instructions.toArray();
            for (int i = 0; i < insns.length; i++) {
                AbstractInsnNode insn = insns[i];
                if (insn instanceof FieldInsnNode fieldInsn && fieldInsn.getOpcode() == Opcodes.GETFIELD) {
                    if (isNumericDesc(fieldInsn.desc)) {
                        addNumericFieldCandidate(item.hostClass, fieldInsn, found);
                    } else if (STRING.equals(fieldInsn.desc)) {
                        addStringFieldCandidate(item.hostClass, fieldInsn, found);
                    } else if (fieldInsn.desc.startsWith("L") && item.depth < MAX_CALL_DEPTH) {
                        // 1-hop nested holder object field: e.g. this.box.hp or this.box.getValue()
                        inspectNestedField(item.hostClass, fieldInsn, insns, i, found);
                    }
                } else if (insn instanceof FieldInsnNode staticField
                        && staticField.getOpcode() == Opcodes.GETSTATIC
                        && ACCESSOR.equals(staticField.desc)) {
                    addSynchedAccessorCandidate(item.hostClass, staticField, found);
                } else if (insn instanceof MethodInsnNode call && item.depth < MAX_CALL_DEPTH) {
                    if ((call.getOpcode() == Opcodes.INVOKESPECIAL || call.getOpcode() == Opcodes.INVOKEVIRTUAL)
                            && isSameHierarchy(item.hostClass, call.owner)
                            && !"net/minecraft/world/entity/LivingEntity".equals(call.owner)
                            && !"getMaxHealth".equals(call.name)) {
                        Class<?> targetClass = findClassInHierarchy(item.hostClass, call.owner);
                        if (targetClass != null) {
                            ClassNode targetNode = loadClassNode(targetClass, classNodes);
                            if (targetNode != null) {
                                queue.add(new WorkItem(targetClass, targetNode, call.name, call.desc, item.depth + 1));
                            }
                        }
                    }
                }
            }
        }
        return List.copyOf(found.values());
    }

    private static void addNumericFieldCandidate(Class<?> hostClass, FieldInsnNode fieldInsn,
                                                 Map<String, CandidateSlot> found) {
        if (IGNORED_VANILLA_FIELDS.contains(fieldInsn.name)) return;
        try {
            Field field = resolveField(hostClass, fieldInsn.owner, fieldInsn.name);
            if (field == null || Modifier.isStatic(field.getModifiers()) || Modifier.isFinal(field.getModifiers())) return;
            if (!isNumericClass(field.getType()) || !field.trySetAccessible()) return;
            String key = "field:" + field.getDeclaringClass().getName() + "#" + field.getName();
            found.putIfAbsent(key, new NumericFieldSlot(field));
        } catch (Throwable ignored) {
        }
    }

    private static void addStringFieldCandidate(Class<?> hostClass, FieldInsnNode fieldInsn,
                                                Map<String, CandidateSlot> found) {
        try {
            Field field = resolveField(hostClass, fieldInsn.owner, fieldInsn.name);
            if (field == null || Modifier.isStatic(field.getModifiers()) || Modifier.isFinal(field.getModifiers())) return;
            if (field.getType() != String.class || !field.trySetAccessible()) return;
            String key = "str:" + field.getDeclaringClass().getName() + "#" + field.getName();
            found.putIfAbsent(key, new StringCandidate(new StringSlot(field, null)));
        } catch (Throwable ignored) {
        }
    }

    private static void inspectNestedField(Class<?> hostClass, FieldInsnNode outerFieldInsn,
                                           AbstractInsnNode[] insns, int index,
                                           Map<String, CandidateSlot> found) {
        Field outerField = resolveField(hostClass, outerFieldInsn.owner, outerFieldInsn.name);
        if (outerField == null || Modifier.isStatic(outerField.getModifiers()) || !outerField.trySetAccessible()) return;
        Class<?> holderType = outerField.getType();
        if (holderType.isPrimitive() || holderType.getName().startsWith("java.")
                || holderType.getName().startsWith("net.minecraft.")) return;

        // Check immediate next GETFIELD on the holder object
        for (int j = index + 1; j < Math.min(insns.length, index + 5); j++) {
            AbstractInsnNode next = insns[j];
            if (next.getOpcode() < 0) continue;
            if (next instanceof FieldInsnNode inner && inner.getOpcode() == Opcodes.GETFIELD
                    && isNumericDesc(inner.desc)) {
                Field innerField = resolveField(holderType, inner.owner, inner.name);
                if (innerField != null && !Modifier.isStatic(innerField.getModifiers())
                        && !Modifier.isFinal(innerField.getModifiers())
                        && isNumericClass(innerField.getType()) && innerField.trySetAccessible()) {
                    String key = "nested:" + outerField.getName() + "." + innerField.getName();
                    found.putIfAbsent(key, new NestedNumericFieldSlot(outerField, innerField));
                }
            }
            break;
        }
        // Also inspect simple numeric fields on the holder class itself (for getter-based wrappers)
        for (Field innerField : holderType.getDeclaredFields()) {
            if (Modifier.isStatic(innerField.getModifiers()) || Modifier.isFinal(innerField.getModifiers())) continue;
            if (isNumericClass(innerField.getType()) && innerField.trySetAccessible()) {
                String key = "nested:" + outerField.getName() + "." + innerField.getName();
                found.putIfAbsent(key, new NestedNumericFieldSlot(outerField, innerField));
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static void addSynchedAccessorCandidate(Class<?> hostClass, FieldInsnNode staticField,
                                                    Map<String, CandidateSlot> found) {
        try {
            Field field = resolveField(hostClass, staticField.owner, staticField.name);
            if (field == null || !Modifier.isStatic(field.getModifiers()) || !field.trySetAccessible()) return;
            Object val = field.get(null);
            if (!(val instanceof EntityDataAccessor<?> accessor)) return;
            if (accessor == LivingHealthDataAccessor.academy$healthAccessor()) return;
            String key = "synched:" + field.getDeclaringClass().getName() + "#" + field.getName();
            if (accessor.serializer() == EntityDataSerializers.FLOAT) {
                found.putIfAbsent(key, new SynchedFloatSlot(field, (EntityDataAccessor<Float>) accessor));
            } else if (accessor.serializer() == EntityDataSerializers.INT) {
                found.putIfAbsent(key, new SynchedIntSlot(field, (EntityDataAccessor<Integer>) accessor));
            } else if (accessor.serializer() == EntityDataSerializers.STRING) {
                found.putIfAbsent(key, new StringCandidate(new StringSlot(field, (EntityDataAccessor<String>) accessor)));
            }
        } catch (Throwable ignored) {
        }
    }

    private static @Nullable StringSlot detectLegacyStringSlot(Class<?> owner, ClassNode model,
                                                               List<AbstractInsnNode> code)
            throws IOException, ReflectiveOperationException {
        if (code.size() == 3 && loadsThis(code.getFirst()) && code.get(1) instanceof MethodInsnNode call
                && (call.getOpcode() == Opcodes.INVOKESPECIAL || call.getOpcode() == Opcodes.INVOKEVIRTUAL)
                && call.owner.equals(model.name)
                && call.desc.equals("()F") && code.getLast().getOpcode() == Opcodes.FRETURN) {
            if (!Modifier.isPrivate(owner.getDeclaredMethod(call.name).getModifiers())) return null;
            code = instructions(model, call.name, "()F");
        }
        if ((code.size() != 4 && code.size() != 7) || !loadsThis(code.getFirst())
                || !invokes(code.get(code.size() - 2), Opcodes.INVOKESTATIC, "Ljava/lang/Float;",
                "parseFloat", "(Ljava/lang/String;)F") || code.getLast().getOpcode() != Opcodes.FRETURN) return null;

        if (code.size() == 4 && code.get(1) instanceof FieldInsnNode field
                && field.getOpcode() == Opcodes.GETFIELD && field.desc.equals(STRING)) {
            var storage = field(owner, field);
            if (storage.getType() == String.class && !Modifier.isStatic(storage.getModifiers())
                    && storage.trySetAccessible()) return new StringSlot(storage, null);
        }
        if (code.size() == 7 && code.get(1) instanceof MethodInsnNode data
                && data.getOpcode() == Opcodes.INVOKEVIRTUAL && data.name.equals("getEntityData")
                && data.desc.equals("()" + ENTITY_DATA)
                && code.get(2) instanceof FieldInsnNode key && key.getOpcode() == Opcodes.GETSTATIC
                && key.desc.equals(ACCESSOR)
                && invokes(code.get(3), Opcodes.INVOKEVIRTUAL, ENTITY_DATA, "get",
                "(" + ACCESSOR + ")Ljava/lang/Object;")
                && code.get(4) instanceof TypeInsnNode cast && cast.getOpcode() == Opcodes.CHECKCAST
                && ("L" + cast.desc + ";").equals(STRING)) {
            var storage = field(owner, key);
            if (Modifier.isStatic(storage.getModifiers()) && Modifier.isFinal(storage.getModifiers())
                    && storage.trySetAccessible()
                    && storage.get(null) instanceof EntityDataAccessor<?> accessor
                    && accessor.serializer() == EntityDataSerializers.STRING) {
                @SuppressWarnings("unchecked") var text = (EntityDataAccessor<String>) accessor;
                return new StringSlot(storage, text);
            }
        }
        return null;
    }

    private static @Nullable ClassNode loadClassNode(Class<?> type, Map<String, ClassNode> cache) {
        String key = type.getName().replace('.', '/');
        ClassNode existing = cache.get(key);
        if (existing != null) return existing;
        String resource = "/" + key + ".class";
        try (var stream = type.getResourceAsStream(resource)) {
            if (stream == null) return null;
            var model = new ClassNode();
            new ClassReader(stream).accept(model, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            cache.put(key, model);
            return model;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static @Nullable MethodNode findMethodNode(ClassNode model, String name, String desc) {
        for (var method : model.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return method;
        }
        return null;
    }

    private static boolean isSameHierarchy(Class<?> hostClass, String internalOwner) {
        return findClassInHierarchy(hostClass, internalOwner) != null;
    }

    private static @Nullable Class<?> findClassInHierarchy(Class<?> hostClass, String internalOwner) {
        for (Class<?> c = hostClass; c != null && c != Object.class; c = c.getSuperclass()) {
            if (c.getName().replace('.', '/').equals(internalOwner)) return c;
        }
        return null;
    }

    private static @Nullable Field resolveField(Class<?> hostClass, String internalOwner, String fieldName) {
        for (Class<?> c = hostClass; c != null && c != Object.class; c = c.getSuperclass()) {
            if (c.getName().replace('.', '/').equals(internalOwner)) {
                try {
                    return c.getDeclaredField(fieldName);
                } catch (NoSuchFieldException ignored) {
                }
            }
        }
        for (Class<?> c = hostClass; c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                return c.getDeclaredField(fieldName);
            } catch (NoSuchFieldException ignored) {
            }
        }
        return null;
    }

    private static boolean isNumericDesc(String desc) {
        return "F".equals(desc) || "D".equals(desc) || "I".equals(desc) || "J".equals(desc);
    }

    private static boolean isNumericClass(Class<?> type) {
        return type == float.class || type == double.class || type == int.class || type == long.class
                || type == Float.class || type == Double.class || type == Integer.class || type == Long.class;
    }

    private static boolean isIntegralClass(Class<?> type) {
        return type == int.class || type == long.class || type == Integer.class || type == Long.class;
    }

    private static @Nullable Object coerceNumeric(Class<?> type, double value) {
        if (!Double.isFinite(value)) return null;
        if (type == float.class || type == Float.class) return (float) value;
        if (type == double.class || type == Double.class) return value;
        if (type == int.class || type == Integer.class) return (int) Math.round(value);
        if (type == long.class || type == Long.class) return Math.round(value);
        return null;
    }

    private static boolean constantFloat(AbstractInsnNode instruction) {
        return instruction instanceof LdcInsnNode constant && constant.cst instanceof Float
                || instruction.getOpcode() >= Opcodes.FCONST_0 && instruction.getOpcode() <= Opcodes.FCONST_2;
    }

    private static List<AbstractInsnNode> instructions(ClassNode model, String name, String desc) {
        return model.methods.stream()
                .filter(method -> method.name.equals(name) && method.desc.equals(desc))
                .findFirst().stream().flatMap(method -> Arrays.stream(method.instructions.toArray()))
                .filter(instruction -> instruction.getOpcode() >= 0).toList();
    }

    private static Field field(Class<?> type, FieldInsnNode reference) throws NoSuchFieldException {
        for (var owner = type; owner != null; owner = owner.getSuperclass()) {
            if (owner.getName().replace('.', '/').equals(reference.owner)) {
                return owner.getDeclaredField(reference.name);
            }
        }
        throw new NoSuchFieldException(reference.name);
    }

    private static boolean loadsThis(AbstractInsnNode instruction) {
        return instruction instanceof VarInsnNode load && load.getOpcode() == Opcodes.ALOAD && load.var == 0;
    }

    private static boolean invokes(AbstractInsnNode instruction, int opcode, String owner, String name, String type) {
        return instruction instanceof MethodInsnNode call && call.getOpcode() == opcode
                && ("L" + call.owner + ";").equals(owner)
                && call.name.equals(name) && call.desc.equals(type);
    }

    record Shape(boolean constant, @Nullable StringSlot slot, List<CandidateSlot> candidates) {
        boolean hasCandidates() {
            return !candidates.isEmpty();
        }
    }

    private record CalibratedSlot(CandidateSlot slot, double slope) {}

    interface CandidateSlot {
        double readDouble(Object entity);
        boolean writeDouble(Object entity, double value);
        boolean isIntegral();
        String description();
    }

    private record NumericFieldSlot(Field field) implements CandidateSlot {
        @Override
        public double readDouble(Object entity) {
            try {
                Object value = field.get(entity);
                return value instanceof Number n ? n.doubleValue() : Double.NaN;
            } catch (Throwable ignored) {
                return Double.NaN;
            }
        }

        @Override
        public boolean writeDouble(Object entity, double value) {
            Object boxed = coerceNumeric(field.getType(), value);
            if (boxed == null) return false;
            try {
                field.set(entity, boxed);
                return true;
            } catch (Throwable ignored) {
                return false;
            }
        }

        @Override
        public boolean isIntegral() {
            return isIntegralClass(field.getType());
        }

        @Override
        public String description() {
            return "calibrated_field:" + field.getDeclaringClass().getSimpleName() + "." + field.getName();
        }
    }

    private record NestedNumericFieldSlot(Field outerField, Field innerField) implements CandidateSlot {
        @Override
        public double readDouble(Object entity) {
            try {
                Object holder = outerField.get(entity);
                if (holder == null) return Double.NaN;
                Object value = innerField.get(holder);
                return value instanceof Number n ? n.doubleValue() : Double.NaN;
            } catch (Throwable ignored) {
                return Double.NaN;
            }
        }

        @Override
        public boolean writeDouble(Object entity, double value) {
            Object boxed = coerceNumeric(innerField.getType(), value);
            if (boxed == null) return false;
            try {
                Object holder = outerField.get(entity);
                if (holder == null) return false;
                innerField.set(holder, boxed);
                return true;
            } catch (Throwable ignored) {
                return false;
            }
        }

        @Override
        public boolean isIntegral() {
            return isIntegralClass(innerField.getType());
        }

        @Override
        public String description() {
            return "calibrated_nested:" + outerField.getName() + "." + innerField.getName();
        }
    }

    private record SynchedFloatSlot(Field field, EntityDataAccessor<Float> accessor) implements CandidateSlot {
        @Override
        public double readDouble(Object entity) {
            if (!(entity instanceof LivingEntity living)) return Double.NaN;
            try {
                Float v = living.getEntityData().get(accessor);
                return v == null ? Double.NaN : v;
            } catch (Throwable ignored) {
                return Double.NaN;
            }
        }

        @Override
        public boolean writeDouble(Object entity, double value) {
            if (!(entity instanceof LivingEntity living) || !Double.isFinite(value)) return false;
            try {
                living.getEntityData().set(accessor, (float) value);
                return true;
            } catch (Throwable ignored) {
                return false;
            }
        }

        @Override
        public boolean isIntegral() {
            return false;
        }

        @Override
        public String description() {
            return "calibrated_synched_float:" + field.getName();
        }
    }

    private record SynchedIntSlot(Field field, EntityDataAccessor<Integer> accessor) implements CandidateSlot {
        @Override
        public double readDouble(Object entity) {
            if (!(entity instanceof LivingEntity living)) return Double.NaN;
            try {
                Integer v = living.getEntityData().get(accessor);
                return v == null ? Double.NaN : v;
            } catch (Throwable ignored) {
                return Double.NaN;
            }
        }

        @Override
        public boolean writeDouble(Object entity, double value) {
            if (!(entity instanceof LivingEntity living) || !Double.isFinite(value)) return false;
            try {
                living.getEntityData().set(accessor, (int) Math.round(value));
                return true;
            } catch (Throwable ignored) {
                return false;
            }
        }

        @Override
        public boolean isIntegral() {
            return true;
        }

        @Override
        public String description() {
            return "calibrated_synched_int:" + field.getName();
        }
    }

    private record StringCandidate(StringSlot slot) implements CandidateSlot {
        @Override
        public double readDouble(Object entity) {
            if (!(entity instanceof LivingEntity living)) return Double.NaN;
            float v = slot.read(living);
            return Float.isFinite(v) ? v : Double.NaN;
        }

        @Override
        public boolean writeDouble(Object entity, double value) {
            return entity instanceof LivingEntity living && Double.isFinite(value)
                    && slot.write(living, (float) value);
        }

        @Override
        public boolean isIntegral() {
            return false;
        }

        @Override
        public String description() {
            return slot.description();
        }
    }

    record StringSlot(Field field, @Nullable EntityDataAccessor<String> accessor) {
        private @Nullable String stored(LivingEntity entity) throws IllegalAccessException {
            return accessor != null ? entity.getEntityData().get(accessor) : (String) field.get(entity);
        }

        float read(LivingEntity entity) {
            try {
                var value = stored(entity);
                return value == null ? Float.NaN : Float.parseFloat(value);
            } catch (IllegalAccessException | RuntimeException ignored) {
                return Float.NaN;
            }
        }

        boolean write(LivingEntity entity, float value) {
            try {
                var previous = stored(entity);
                if (previous == null || !Float.isFinite(Float.parseFloat(previous))) return false;
                boolean hexadecimal = previous.indexOf('x') >= 0 || previous.indexOf('X') >= 0;
                String encoded = hexadecimal ? Float.toHexString(value) : Float.toString(value);
                if (accessor != null) entity.getEntityData().set(accessor, encoded);
                else if (!Modifier.isFinal(field.getModifiers())) field.set(entity, encoded);
                else return false;
                return Float.compare(read(entity), value) == 0;
            } catch (IllegalAccessException | RuntimeException ignored) {
                return false;
            }
        }

        String description() {
            return (accessor != null ? "entity_data_string:" : "field_string:")
                    + field.getDeclaringClass().getSimpleName() + "." + field.getName();
        }
    }

    @SuppressWarnings("unchecked")
    private static List<MirrorStringAccessor> collectMirrorStringAccessors(Class<?> type) {
        List<MirrorStringAccessor> result = new ArrayList<>();
        for (Class<?> c = type; c != null && c != LivingEntity.class && c != Object.class; c = c.getSuperclass()) {
            for (Field field : c.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers())) continue;
                if (!EntityDataAccessor.class.isAssignableFrom(field.getType())) continue;
                if (field.getName().toLowerCase(Locale.ROOT).contains("max")) continue;
                try {
                    if (!field.trySetAccessible()) continue;
                    Object val = field.get(null);
                    if (val instanceof EntityDataAccessor<?> accessor
                            && accessor.serializer() == EntityDataSerializers.STRING) {
                        result.add(new MirrorStringAccessor((EntityDataAccessor<String>) accessor));
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return List.copyOf(result);
    }

    private static void syncMirrorStringAccessors(LivingEntity entity, float before, float after) {
        List<MirrorStringAccessor> mirrors = MIRROR_STRING_CACHE.get(entity.getClass());
        if (mirrors.isEmpty()) return;
        SynchedEntityData data = entity.getEntityData();
        for (MirrorStringAccessor mirror : mirrors) {
            try {
                String current = data.get(mirror.accessor);
                if (current == null || current.isEmpty()) continue;
                float parsed = Float.parseFloat(current);
                if (!Float.isFinite(parsed) || !matchesHealth(parsed, before)) continue;
                boolean hexadecimal = current.indexOf('x') >= 0 || current.indexOf('X') >= 0;
                String encoded = hexadecimal ? Float.toHexString(after) : Float.toString(after);
                SynchedDataBridge.writeDirect(data, mirror.accessor, encoded);
            } catch (Throwable ignored) {
            }
        }
    }

    private record MirrorStringAccessor(EntityDataAccessor<String> accessor) {}

    private static final class SynchedDataBridge {
        private static final @Nullable Field ITEMS_FIELD = resolveItemsField();
        private static final @Nullable Field DIRTY_FIELD = resolveDirtyField();

        private static @Nullable Field resolveItemsField() {
            for (Field f : SynchedEntityData.class.getDeclaredFields()) {
                if (f.getType().isArray() && f.getType().getComponentType() == SynchedEntityData.DataItem.class) {
                    if (f.trySetAccessible()) return f;
                }
            }
            return null;
        }

        private static @Nullable Field resolveDirtyField() {
            for (Field f : SynchedEntityData.class.getDeclaredFields()) {
                if (f.getType() == boolean.class && !Modifier.isStatic(f.getModifiers())) {
                    if (f.trySetAccessible()) return f;
                }
            }
            return null;
        }

        @SuppressWarnings("unchecked")
        static boolean writeDirect(SynchedEntityData data, EntityDataAccessor<String> accessor, String value) {
            if (ITEMS_FIELD == null) return false;
            try {
                SynchedEntityData.DataItem<?>[] items = (SynchedEntityData.DataItem<?>[]) ITEMS_FIELD.get(data);
                int id = accessor.id();
                if (items == null || id < 0 || id >= items.length) return false;
                SynchedEntityData.DataItem<String> item = (SynchedEntityData.DataItem<String>) items[id];
                if (item == null || item.getAccessor() != accessor) return false;
                if (value.equals(item.getValue())) return true;
                item.setValue(value);
                item.setDirty(true);
                if (DIRTY_FIELD != null) {
                    DIRTY_FIELD.setBoolean(data, true);
                }
                return true;
            } catch (Throwable ignored) {
                return false;
            }
        }
    }
}
