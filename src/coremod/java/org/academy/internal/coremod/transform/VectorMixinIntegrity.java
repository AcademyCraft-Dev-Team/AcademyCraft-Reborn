package org.academy.internal.coremod.transform;

import net.neoforged.neoforgespi.transformation.ClassProcessor;
import net.neoforged.neoforgespi.transformation.ClassProcessorIds;
import net.neoforged.neoforgespi.transformation.ProcessorName;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.Handle;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.tree.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.Function;

/** Restores owned execution code after Mixin validation, without removing linkage structure. */
final class VectorMixinIntegrity {
    private static final Logger LOGGER = LoggerFactory.getLogger(VectorMixinIntegrity.class);
    private static final String MERGED = "Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;";
    static final ProcessorName CAPTURE = new ProcessorName("academy", "vector_baseline");
    static final ProcessorName RESTORE = new ProcessorName("academy", "vector_integrity");
    private final Map<Key, ClassNode> baselines = new ConcurrentHashMap<>();
    private final Set<String> reported = ConcurrentHashMap.newKeySet();

    ClassProcessor captureProcessor() { return new Capture(); }
    ClassProcessor restoreProcessor() { return new Restore(); }

    private abstract static class Processor implements ClassProcessor {
        @Override public boolean handlesClass(SelectionContext context) {
            return !context.empty() && (CameraIntegrity.targets(context.type().getInternalName())
                    || VectorIntegrityPolicy.protects(context.type().getInternalName()));
        }
    }

    private final class Capture extends Processor {
        @Override public ProcessorName name() { return CAPTURE; }
        @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }
        @Override public Set<ProcessorName> runsAfter() {
            return Set.of(ClassProcessorIds.ACCESS_TRANSFORMERS, ClassProcessorIds.COMPUTING_FRAMES);
        }
        @Override public ComputeFlags processClass(TransformationContext context) {
            var key = key(context);
            baselines.computeIfAbsent(key, ignored -> copy(context.node()));
            return ComputeFlags.NO_REWRITE;
        }
    }

    private final class Restore extends Processor {
        private final MixinInjectorMetadata metadata = new MixinInjectorMetadata();
        @Override public ProcessorName name() { return RESTORE; }
        @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.SIMPLE_PROCESSORS_GROUP); }
        @Override public Set<ProcessorName> runsAfter() { return Set.of(CAPTURE, ClassProcessorIds.MIXIN, ClassProcessorIds.COMPUTING_FRAMES); }
        @Override public ComputeFlags processClass(TransformationContext context) {
            var baseline = baselines.get(key(context));
            if (baseline == null) return ComputeFlags.NO_REWRITE;
            if (CameraIntegrity.targets(baseline.name)) {
                int restored = CameraIntegrity.install(baseline, context.node());
                if (restored == 0) return ComputeFlags.NO_REWRITE;
                context.audit("camera-integrity", Integer.toString(restored));
                return ComputeFlags.COMPUTE_FRAMES;
            }
            int changed = restore(baseline, context.node(), VectorMixinIntegrity.this::ownedMixin,
                    method -> metadata.find(context.node(), method));
            if (changed == 0) return ComputeFlags.NO_REWRITE;
            context.audit("vector-mixin-integrity", Integer.toString(changed));
            if (reported.add(context.node().name)) LOGGER.info("Restored {} protected method bodies in {} after unauthorized Mixin contributions", changed, context.node().name);
            return ComputeFlags.COMPUTE_FRAMES;
        }
    }

    private static Key key(ClassProcessor.TransformationContext context) {
        return new Key(context.node().name, HexFormat.of().formatHex(context.initialSha256()));
    }

    /** Trust the actual Academy mod contents, never an org.academy-looking Mixin name. */
    private boolean ownedMixin(String name) {
        return MixinArtifactAuthority.isAuthorized(name);
    }

    static int restore(ClassNode baseline, ClassNode woven, Predicate<String> authorized) {
        return restore(baseline, woven, authorized, MixinInjectorMetadata::direct);
    }

    static int restore(ClassNode baseline, ClassNode woven, Predicate<String> authorized,
                       Function<MethodNode, AnnotationNode> metadata) {
        Map<String, MethodNode> originals = new HashMap<>();
        baseline.methods.forEach(method -> originals.put(method.name + method.desc, method));
        Set<String> denied = new HashSet<>();
        Set<String> allowed = new HashSet<>();
        for (var method : woven.methods) {
            if (method.name.startsWith(UNPROTECTED)) continue;
            var origin = origin(method);
            if (origin != null) (authorized.test(origin) ? allowed : denied).add(method.name + method.desc);
        }
        boolean deniedInitializer = false, allowedInitializer = false;
        Set<String> deniedFields = new HashSet<>();
        for (var field : woven.fields) {
            var origin = origin(field.visibleAnnotations);
            if (origin != null) {
                if (authorized.test(origin)) allowedInitializer = true;
                else { deniedInitializer = true; deniedFields.add(field.name + field.desc); }
            }
        }
        if (denied.isEmpty() && !deniedInitializer) return 0;
        // Reachability also catches nested WrapMethod chains and synthetic operation bridges.
        Set<String> affected = VectorMixinNeutralizer.reachable(woven, denied);
        Set<String> allowedReach = VectorMixinNeutralizer.reachable(woven, allowed);
        Map<String, AnnotationNode> injectors = new HashMap<>();
        Map<String, AbstractInsnNode> redirects = new HashMap<>();
        Set<String> unreplayable = new HashSet<>();
        for (var method : woven.methods) {
            String key = method.name + method.desc;
            if (!denied.contains(key)) continue;
            var injector = metadata.apply(method);
            if (injector != null) injectors.put(key, injector);
            if (injector != null && injector.desc.equals(MixinInjectorMetadata.REDIRECT)
                    || injector == null && method.name.startsWith("redirect$")) {
                var operation = VectorMixinNeutralizer.redirectOperation(baseline, method, injector);
                if (operation == null) {
                    unreplayable.add(key);
                    LOGGER.warn("Cannot uniquely replay unauthorized Redirect {}.{}; affected protected methods use their baseline body", woven.name, key);
                } else redirects.put(key, operation);
            }
        }
        var requiresBaseline = VectorMixinNeutralizer.reachable(woven, unreplayable);
        int changed = 0;
        var initialMethods = List.copyOf(woven.methods);
        boolean shared = initialMethods.stream().anyMatch(method -> originals.containsKey(method.name + method.desc)
                && affected.contains(method.name + method.desc) && sharedGate(woven.name, method) != null
                && missingGate(method));
        // Preserve a separate extension graph before any original handler is revoked. A class may
        // contain both gated and unconditional methods; their handler bodies must not be shared.
        var unprotectedHelpers = shared ? copyUnprotectedHelpers(woven, originals) : Map.<String, String>of();
        for (var method : initialMethods) {
            if (method.name.startsWith(UNPROTECTED)) continue;
            String key = method.name + method.desc;
            var original = originals.get(key);
            if (original != null && method.name.startsWith("<") && deniedInitializer
                    && !allowedInitializer && !allowedReach.contains(key)) {
                replaceCode(method, original);
                changed++;
                continue;
            }
            if (original != null && method.name.startsWith("<") && deniedInitializer) {
                int removed = removeConstantInitializers(woven.name, method, deniedFields);
                if (removed < 0) { replaceCode(method, original); changed++; }
                else changed += removed;
            }
            if (original != null && affected.contains(key)) {
                var gate = sharedGate(woven.name, method);
                if (gate != null) {
                    if (missingGate(method)) {
                        var protectedBody = allowedReach.contains(key) && !denied.contains(key)
                                && !requiresBaseline.contains(key) ? copy(method, method.name) : original;
                        restoreShared(woven, method, protectedBody, gate, unprotectedHelpers);
                        changed++;
                    }
                    continue;
                }
                // If an authorized callback shares this method, neutralize only denied callbacks.
                boolean mixed = allowedReach.contains(key) && !requiresBaseline.contains(key);
                if (!mixed || denied.contains(key)) { replaceCode(method, original); changed++; }
            } else if (original == null && denied.contains(key)) {
                // Keep added ABI (including Accessor interfaces), but revoke mutable private bridges.
                if (isReadOnlyAccessor(method, woven.name)) continue;
                VectorMixinNeutralizer.neutralize(method, injectors.get(key), redirects.get(key));
                changed++;
            }
        }
        return changed;
    }

    private static Gate sharedGate(String owner, MethodNode method) {
        if (method.name.startsWith("<") || method.name.startsWith("academy$unprotected$")) return null;
        if (owner.startsWith("org/academy/internal/common/ability/accelerator/")) return null;
        var parameters = Type.getArgumentTypes(method.desc);
        int local = (method.access & Opcodes.ACC_STATIC) == 0 ? 1 : 0;
        for (var parameter : parameters) {
            if (owner.equals("org/academy/internal/server/time/TemporalRuntime")
                    && method.name.equals("effectiveScale") && parameter.getDescriptor().equals("Lnet/minecraft/world/entity/Entity;"))
                return new Gate(local, "isTemporalProtected", parameter.getDescriptor());
            if (!owner.startsWith("org/academy/internal/server/time/")
                    && parameter.getDescriptor().equals("Lnet/minecraft/world/damagesource/DamageSource;"))
                return new Gate(local, "isVectorDamage", parameter.getDescriptor());
            if (owner.equals("org/academy/internal/common/world/damagesource/AcademyDamageRules")
                    && parameter.getDescriptor().equals("Lnet/neoforged/neoforge/common/damagesource/DamageContainer;"))
                return new Gate(local, "isVectorDamage", parameter.getDescriptor());
            local += parameter.getSize();
        }
        return null;
    }

    private static final String GATE = "org/academy/internal/common/authority/VectorIntegrityRuntime";
    private static final String UNPROTECTED = "academy$unprotected$";

    private static boolean missingGate(MethodNode method) {
        for (var instruction : method.instructions) if (instruction instanceof MethodInsnNode call && call.owner.equals(GATE)) return false;
        return true;
    }

    private static void restoreShared(ClassNode owner, MethodNode target, MethodNode baseline, Gate gate,
                                      Map<String, String> unprotectedHelpers) {
        String name = unprotectedName(owner, target);
        var extension = privateCopy(target, name);
        remapHelperCalls(owner, extension, unprotectedHelpers);
        owner.methods.add(extension);
        replaceCode(target, baseline);
        var fallback = new LabelNode();
        var entry = new InsnList();
        entry.add(new VarInsnNode(Opcodes.ALOAD, gate.local));
        entry.add(new MethodInsnNode(Opcodes.INVOKESTATIC, GATE, gate.method, "(" + gate.parameter + ")Z", false));
        entry.add(new JumpInsnNode(Opcodes.IFEQ, fallback));
        target.instructions.insert(entry);
        target.instructions.add(fallback);
        boolean isStatic = (target.access & Opcodes.ACC_STATIC) != 0;
        int local = 0;
        if (!isStatic) { target.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0)); local = 1; }
        for (var argument : Type.getArgumentTypes(target.desc)) {
            target.instructions.add(new VarInsnNode(argument.getOpcode(Opcodes.ILOAD), local));
            local += argument.getSize();
        }
        target.instructions.add(new MethodInsnNode(isStatic ? Opcodes.INVOKESTATIC : Opcodes.INVOKESPECIAL,
                owner.name, name, target.desc, false));
        target.instructions.add(new InsnNode(Type.getReturnType(target.desc).getOpcode(Opcodes.IRETURN)));
    }

    private record Gate(int local, String method, String parameter) {}

    /** Mixed initializers are only separable when their whole value producer is a side-effect-free constant. */
    private static int removeConstantInitializers(String owner, MethodNode method, Set<String> deniedFields) {
        int changed = 0;
        boolean unresolved = false;
        for (var instruction : method.instructions.toArray()) {
            if (!(instruction instanceof FieldInsnNode field) || !field.owner.equals(owner)
                    || !deniedFields.contains(field.name + field.desc)
                    || field.getOpcode() != Opcodes.PUTFIELD && field.getOpcode() != Opcodes.PUTSTATIC) continue;
            var value = previousCode(field);
            if (value == null || !constant(value)) { unresolved = true; continue; }
            var receiver = field.getOpcode() == Opcodes.PUTFIELD ? previousCode(value) : null;
            if (field.getOpcode() == Opcodes.PUTFIELD && (!(receiver instanceof VarInsnNode variable)
                    || variable.getOpcode() != Opcodes.ALOAD || variable.var != 0)) { unresolved = true; continue; }
            if (receiver != null) method.instructions.remove(receiver);
            method.instructions.remove(value);
            method.instructions.remove(field);
            changed++;
        }
        if (unresolved) LOGGER.warn("Cannot isolate side effects of mixed Mixin initializers in {}{}; restoring the baseline initializer", owner, method.desc);
        return unresolved ? -1 : changed;
    }

    private static AbstractInsnNode previousCode(AbstractInsnNode instruction) {
        var previous = instruction.getPrevious();
        while (previous instanceof LineNumberNode || previous instanceof FrameNode) previous = previous.getPrevious();
        // Labels can be control-flow join points; never remove a producer across them.
        return previous;
    }

    private static boolean constant(AbstractInsnNode instruction) {
        int opcode = instruction.getOpcode();
        if (opcode >= Opcodes.ACONST_NULL && opcode <= Opcodes.DCONST_1
                || opcode == Opcodes.BIPUSH || opcode == Opcodes.SIPUSH) return true;
        return instruction instanceof LdcInsnNode constant && (constant.cst instanceof Number
                || constant.cst instanceof String);
    }

    private static Map<String, String> copyUnprotectedHelpers(ClassNode owner, Map<String, MethodNode> originals) {
        Map<String, String> names = new HashMap<>();
        var copies = new ArrayList<MethodNode>();
        for (var method : List.copyOf(owner.methods)) {
            if (originals.containsKey(method.name + method.desc) || method.name.startsWith("<")
                    || method.name.startsWith(UNPROTECTED)
                    || (method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) continue;
            String name = unprotectedName(owner, method);
            names.put(method.name + method.desc, name);
            var copy = privateCopy(method, name);
            copies.add(copy);
            owner.methods.add(copy);
        }
        copies.forEach(method -> remapHelperCalls(owner, method, names));
        return names;
    }

    private static String unprotectedName(ClassNode owner, MethodNode method) {
        String base = UNPROTECTED + method.name + "$" + Integer.toUnsignedString(method.desc.hashCode(), 16);
        String name = base;
        int suffix = 0;
        while (hasMethod(owner, name, method.desc)) name = base + "$" + ++suffix;
        return name;
    }

    private static boolean hasMethod(ClassNode owner, String name, String descriptor) {
        return owner.methods.stream().anyMatch(method -> method.name.equals(name) && method.desc.equals(descriptor));
    }

    private static MethodNode privateCopy(MethodNode source, String name) {
        var result = copy(source, name);
        result.access = (source.access & (Opcodes.ACC_STATIC | Opcodes.ACC_STRICT | Opcodes.ACC_SYNCHRONIZED
                | Opcodes.ACC_VARARGS | Opcodes.ACC_BRIDGE)) | Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC;
        return result;
    }

    static MethodNode copy(MethodNode source, String name) {
        var result = new MethodNode(Opcodes.ASM9, source.access, name, source.desc, source.signature,
                source.exceptions == null ? null : source.exceptions.toArray(String[]::new));
        source.accept(result);
        return result;
    }

    private static void remapHelperCalls(ClassNode owner, MethodNode method, Map<String, String> names) {
        for (var instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call && call.owner.equals(owner.name)) {
                String name = names.get(call.name + call.desc);
                if (name != null) {
                    call.name = name;
                    if (call.getOpcode() != Opcodes.INVOKESTATIC) call.setOpcode(Opcodes.INVOKESPECIAL);
                }
            } else if (instruction instanceof InvokeDynamicInsnNode dynamic) {
                // ASM's visitor copy retains this mutable array; isolate it before name remapping.
                dynamic.bsmArgs = dynamic.bsmArgs.clone();
                dynamic.bsm = (Handle) remapConstant(owner, dynamic.bsm, names);
                for (int i = 0; i < dynamic.bsmArgs.length; i++)
                    dynamic.bsmArgs[i] = remapConstant(owner, dynamic.bsmArgs[i], names);
            } else if (instruction instanceof LdcInsnNode constant) {
                constant.cst = remapConstant(owner, constant.cst, names);
            }
        }
    }

    private static Object remapConstant(ClassNode owner, Object value, Map<String, String> names) {
        if (value instanceof Handle handle && handle.getOwner().equals(owner.name)) {
            String name = names.get(handle.getName() + handle.getDesc());
            if (name != null) return new Handle(handle.getTag() == Opcodes.H_INVOKESTATIC
                    ? Opcodes.H_INVOKESTATIC : Opcodes.H_INVOKESPECIAL, handle.getOwner(), name,
                    handle.getDesc(), handle.isInterface());
        } else if (value instanceof ConstantDynamic dynamic) {
            Object[] arguments = new Object[dynamic.getBootstrapMethodArgumentCount()];
            for (int i = 0; i < arguments.length; i++)
                arguments[i] = remapConstant(owner, dynamic.getBootstrapMethodArgument(i), names);
            return new ConstantDynamic(dynamic.getName(), dynamic.getDescriptor(),
                    (Handle) remapConstant(owner, dynamic.getBootstrapMethod(), names), arguments);
        }
        return value;
    }

    private static boolean isReadOnlyAccessor(MethodNode method, String owner) {
        var result = Type.getReturnType(method.desc);
        if (Type.getArgumentTypes(method.desc).length != 0 || result.getSort() == Type.VOID
                || result.getSort() == Type.ARRAY) return false;
        // Reading a mutable container grants write access to the protected state it contains.
        // Leases are safe to expose because their mutations enforce the captured artifact owner.
        if (result.getSort() == Type.OBJECT && !Set.of("java/lang/String", "java/util/UUID",
                "net/minecraft/resources/Identifier", "org/academy/api/server/time/TemporalImmunityLease",
                "org/academy/api/server/entity/SurvivalDefenseLease").contains(result.getInternalName())) return false;
        int fields = 0;
        for (var instruction : method.instructions) {
            int opcode = instruction.getOpcode();
            if (opcode < 0 || instruction instanceof VarInsnNode || opcode >= Opcodes.IRETURN && opcode <= Opcodes.ARETURN) continue;
            if (instruction instanceof FieldInsnNode field && field.owner.equals(owner)
                    && (opcode == Opcodes.GETFIELD || opcode == Opcodes.GETSTATIC)) { fields++; continue; }
            return false;
        }
        return fields == 1;
    }

    private static String origin(MethodNode method) {
        return origin(method.visibleAnnotations);
    }

    private static String origin(List<AnnotationNode> annotations) {
        if (annotations != null) for (var annotation : annotations) {
            if (!MERGED.equals(annotation.desc)) continue;
            var source = MixinInjectorMetadata.string(annotation, "mixin");
            if (source != null) return source;
        }
        return null;
    }

    private static void replaceCode(MethodNode target, MethodNode source) {
        var copy = copy(source, source.name);
        target.instructions = copy.instructions;
        target.tryCatchBlocks = copy.tryCatchBlocks;
        target.localVariables = copy.localVariables;
        target.visibleLocalVariableAnnotations = copy.visibleLocalVariableAnnotations;
        target.invisibleLocalVariableAnnotations = copy.invisibleLocalVariableAnnotations;
        target.maxStack = copy.maxStack;
        target.maxLocals = copy.maxLocals;
        target.visibleAnnotations = copy.visibleAnnotations;
        target.invisibleAnnotations = copy.invisibleAnnotations;
    }

    private static ClassNode copy(ClassNode source) {
        var result = new ClassNode();
        source.accept(result);
        return result;
    }

    private record Key(String name, String initialHash) {}
}
