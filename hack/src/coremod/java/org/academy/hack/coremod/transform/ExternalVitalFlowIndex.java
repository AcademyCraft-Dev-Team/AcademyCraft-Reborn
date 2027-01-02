package org.academy.hack.coremod.transform;

import org.jspecify.annotations.Nullable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.Frame;
import org.objectweb.asm.tree.analysis.SourceInterpreter;
import org.objectweb.asm.tree.analysis.SourceValue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.*;
import static org.objectweb.asm.Opcodes.*;

final class ExternalVitalFlowIndex {
    private static final Logger LOGGER = LoggerFactory.getLogger(ExternalVitalFlowIndex.class);
    private static final String PLAYER = "Lnet/minecraft/server/level/ServerPlayer;";
    private static final String READ_INT = "(" + PLAYER + ")I";
    private static final String SEND = "(" + PLAYER + "Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;)V";
    private static final String HIT = "(" + PLAYER + PLAYER + "Lnet/minecraft/world/damagesource/DamageSource;)V";
    private static final Set<String> SUBJECTS = Set.of(PLAYER, "Lnet/minecraft/world/entity/player/Player;",
            "Lnet/minecraft/world/entity/LivingEntity;", "Lnet/minecraft/world/entity/Entity;");
    private static final Set<String> NUMBERS = Set.of("java/lang/Integer", "java/lang/Float", "java/lang/Double", "java/lang/Long");
    private static final Set<String> QUERIES = Set.of("getMaxHealth", "getHealth", "getId", "getUUID", "getX", "getY", "getZ",
            "getGameTime", "players", "distanceToSqr", "position", "level", "getTags", "iterator", "hasNext", "next",
            "startsWith", "substring", "length", "get", "value", "contains", "size", "isEmpty");
    private static final AbstractInsnNode UNKNOWN = new InsnNode(NOP);
    private static final int MAX_METHODS = 4096;
    private final Map<Key, String> reads = new HashMap<>();
    private final Map<Key, Write> writes = new HashMap<>();
    private final Map<Key, Integer> clamps = new HashMap<>();
    private final Map<Key, MethodNode> candidates = new HashMap<>();
    private final Set<String> owners = new HashSet<>();
    private final Set<String> ambiguous = new HashSet<>();
    private final ExternalVitalHudIndex hud = new ExternalVitalHudIndex();
    private volatile Set<Key> matches = Set.of();
    private Set<Key> increases = Set.of();
    private Set<String> targets = Set.of();
    private boolean exhausted;
    private int analyzed;

    private static boolean addition(AbstractInsnNode node) {
        return node.getOpcode() >= IADD && node.getOpcode() <= DADD;
    }

    private record Write(String prefix, int value) {
    }

    private static boolean invoke(AbstractInsnNode node, String name, String desc) {
        return node instanceof MethodInsnNode call && call.name.equals(name) && call.desc.equals(desc)
                && SUBJECTS.contains("L" + call.owner + ";");
    }

    private static double number(AbstractInsnNode node) {
        return switch (node.getOpcode()) {
            case ICONST_M1, ICONST_0, ICONST_1, ICONST_2, ICONST_3, ICONST_4, ICONST_5 -> node.getOpcode() - ICONST_0;
            case FCONST_0, FCONST_1, FCONST_2 -> node.getOpcode() - FCONST_0;
            case DCONST_0, DCONST_1 -> node.getOpcode() - DCONST_0;
            case LCONST_0, LCONST_1 -> node.getOpcode() - LCONST_0;
            case SIPUSH, BIPUSH -> ((IntInsnNode) node).operand;
            case LDC -> ((LdcInsnNode) node).cst instanceof Number value ? value.doubleValue() : Double.NaN;
            default -> Double.NaN;
        };
    }

    void inspect(byte[] bytes, String constants) {
        if (exhausted) return;
        boolean registration = ExternalVitalHudIndex.candidate(constants);
        if (!registration && !constants.contains(HIT) && !constants.contains(READ_INT)
                && !constants.contains("getTags") && !constants.contains("setHealth")) return;
        var node = new ClassNode();
        new ClassReader(bytes).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (!owners.add(node.name)) {
            ambiguous.add(node.name);
            return;
        }
        if (registration) hud.inspect(node);
        for (var method : node.methods) {
            if ((method.access & (ACC_STATIC | ACC_SYNCHRONIZED | ACC_ABSTRACT | ACC_NATIVE)) != ACC_STATIC) continue;
            var arguments = Type.getArgumentTypes(method.desc);
            if (arguments.length == 0 || !SUBJECTS.contains(arguments[0].getDescriptor())) continue;
            if (method.instructions.size() > 2048 || ((long) method.maxStack + method.maxLocals) * method.instructions.size() > 131072)
                continue;
            boolean candidate = HIT.equals(method.desc) || standalone(method);
            if (!candidate && !helper(method)) continue;
            if (++analyzed > MAX_METHODS) {
                exhausted = true;
                LOGGER.warn("External vitality analysis budget exceeded; skipping unverified hit sites");
                return;
            }
            var key = new Key(node.name, method.name, method.desc);
            if (candidate) {
                if (method.tryCatchBlocks.isEmpty()) candidates.put(key, method);
            } else {
                try {
                    summarize(key, new Flow(node.name, method));
                } catch (AnalyzerException | RuntimeException failure) {
                    LOGGER.debug("Skipping ambiguous vitality operation {}", key, failure);
                }
            }
        }
    }

    void finish() {
        var verified = new HashSet<Key>();
        var standalone = new HashSet<Key>();
        var classes = new HashSet<String>();
        var writers = new HashSet<Key>();
        if (!exhausted) candidates.forEach((key, method) -> {
            if (ambiguous.contains(key.owner)) return;
            try {
                var flow = new Flow(key.owner, method);
                if (HIT.equals(method.desc)) {
                    if (attack(flow)) verified.add(key);
                } else {
                    increase(flow).ifPresent(site -> {
                        standalone.add(key);
                        classes.add(key.owner);
                        writers.add(new Key(site.writer));
                    });
                }
            } catch (AnalyzerException | RuntimeException failure) {
                LOGGER.debug("Skipping ambiguous vitality operation {}", key, failure);
            }
        });
        matches = Set.copyOf(verified);
        increases = Set.copyOf(standalone);
        writes.keySet().retainAll(writers);
        classes.addAll(hud.finish(writers, ambiguous));
        targets = Set.copyOf(classes);
        candidates.clear();
        owners.clear();
        LOGGER.info("Indexed {} external vitality hit operations, {} standalone increases, {} HUD bindings",
                matches.size(), increases.size(), hud.size());
    }

    boolean matches(String owner, String name, String desc) {
        return HIT.equals(desc) && matches.contains(new Key(owner, name, desc));
    }

    Set<String> targets() { return targets; }
    boolean target(String owner) {
        return targets.contains(owner);
    }

    ExternalVitalHudIndex hud() {
        return hud;
    }

    Optional<Increase> increase(String owner, MethodNode method) throws AnalyzerException {
        if (!increases.contains(new Key(owner, method.name, method.desc)) || !standalone(method)
                || method.instructions.size() > 2048 || ((long) method.maxStack + method.maxLocals) * method.instructions.size() > 131072)
            return Optional.empty();
        return increase(new Flow(owner, method));
    }

    private static boolean standalone(MethodNode method) {
        if ((method.access & (ACC_STATIC | ACC_SYNCHRONIZED | ACC_ABSTRACT | ACC_NATIVE)) != ACC_STATIC
                || !method.tryCatchBlocks.isEmpty() || !method.desc.startsWith("(" + PLAYER) || !method.desc.endsWith(")V")) return false;
        var args = Type.getArgumentTypes(method.desc);
        for (int i = 1; i < args.length; i++) {
            if (args[i].getSort() != Type.INT && !args[i].getDescriptor().equals("Ljava/lang/String;")) return false;
        }
        boolean read = false;
        boolean add = false;
        for (var node : method.instructions) {
            if (node instanceof MethodInsnNode call && call.getOpcode() == INVOKESTATIC && call.desc.equals(READ_INT)) read = true;
            if (node.getOpcode() == IADD) add = true;
        }
        return read && add;
    }

    private static boolean helper(MethodNode method) {
        for (var instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call && (call.name.equals("getTags") || call.name.equals("setHealth"))) return true;
        }
        return false;
    }

    private void summarize(Key key, Flow flow) {
        if (Type.getReturnType(key.desc).getSort() != Type.VOID) {
            if (flow.calls.stream().anyMatch(call -> !flow.observation(call))) return;
            var prefix = flow.readPrefix();
            if (!prefix.isEmpty()) reads.put(key, prefix);
            return;
        }
        if (!flow.method.tryCatchBlocks.isEmpty()) return;
        var removal = "";
        var replacement = new Write("", -1);
        int clamp = -1;
        for (var call : flow.calls) {
            if (invoke(call, "removeTag", "(Ljava/lang/String;)Z")) {
                if (!removal.isEmpty() || !flow.target(call)) return;
                removal = flow.tagPrefix(flow.stack(call, 0), call);
                if (removal.isEmpty()) return;
            } else if (invoke(call, "addTag", "(Ljava/lang/String;)Z")) {
                if (removal.isEmpty() || replacement.value >= 0 || !flow.target(call)) return;
                if (!(flow.stack(call, 0) instanceof InvokeDynamicInsnNode concat)
                        || !concat.bsm.getOwner().equals("java/lang/invoke/StringConcatFactory")
                        || !concat.bsm.getName().equals("makeConcatWithConstants") || concat.bsmArgs.length != 1
                        || !(removal + '\1').equals(concat.bsmArgs[0]) || Type.getArgumentTypes(concat.desc).length != 1)
                    return;
                int value = flow.argument(flow.stack(concat, 0));
                if (value <= 0) return;
                replacement = new Write(removal, value);
            } else if (invoke(call, "setHealth", "(F)V")) {
                if (clamp >= 0 || !flow.target(call)) return;
                clamp = flow.ceilingArgument(call);
                if (clamp <= 0) return;
            } else if (!flow.permittedEffect(call, -1, replacement.value)) return;
        }
        if (clamp > 0 && removal.isEmpty()) clamps.put(key, clamp);
        if (replacement.value > 0 && clamp < 0) {
            writes.put(key, replacement);
            for (var call : flow.calls) {
                if (call.desc.equals(SEND) && flow.argument(flow.input(call, 0)) == 0
                        && flow.input(call, 1) instanceof TypeInsnNode payload) {
                    bindPayload(key, flow, payload, replacement.value);
                }
            }
        }
    }

    private void bindPayload(Key writer, Flow flow, TypeInsnNode payload, int value) {
        for (var ctor : flow.calls) {
            if (!ctor.name.equals("<init>") || flow.input(ctor, -1) != payload || !ctor.owner.equals(payload.desc)
                    || !(flow.input(ctor, 0) instanceof FieldInsnNode field) || field.getOpcode() != GETSTATIC)
                continue;
            var types = Type.getArgumentTypes(ctor.desc);
            for (int i = 1; i < types.length; i++) {
                if (!types[i].getDescriptor().equals("Lnet/minecraft/world/phys/Vec3;")) continue;
                var vector = flow.input(ctor, i);
                if (vector.getOpcode() != NEW) continue;
                for (var init : flow.calls) {
                    if (!init.owner.equals("net/minecraft/world/phys/Vec3") || !init.name.equals("<init>")
                            || !init.desc.equals("(DDD)V") || flow.input(init, -1) != vector) continue;
                    for (int axis = 0; axis < 3; axis++) {
                        if (flow.argument(flow.input(init, axis)) == value) hud.bind(writer, field, ctor, i, axis);
                    }
                }
            }
        }
    }

    private boolean attack(Flow flow) {
        AbstractInsnNode updated = UNKNOWN;
        int written = -1;
        int clamped = -1;
        for (var call : flow.calls) {
            var key = new Key(call);
            if (ambiguous.contains(key.owner)) return false;
            var write = writes.get(key);
            var clamp = clamps.get(key);
            if (write != null) {
                if (written >= 0 || call.getOpcode() != INVOKESTATIC || !flow.target(call)) return false;
                updated = flow.input(call, write.value);
                if (!increase(flow, updated, write.prefix)) return false;
                written = flow.index(call);
            } else if (clamp != null) {
                if (written < 0 || clamped >= 0 || call.getOpcode() != INVOKESTATIC || !flow.target(call)
                        || flow.input(call, clamp) != updated) return false;
                clamped = flow.index(call);
            } else if (!reads.containsKey(key) && !flow.permittedEffect(call, clamped, -1)) return false;
        }
        return clamped > written && flow.linear(written, clamped);
    }

    private Optional<Increase> increase(Flow flow) {
        var write = flow.calls.stream().filter(call -> writes.containsKey(new Key(call))).toList();
        if (write.size() != 1) return Optional.empty();
        var writer = write.getFirst();
        var state = writes.get(new Key(writer));
        if (writer.getOpcode() != INVOKESTATIC || !flow.target(writer)
                || Type.getArgumentTypes(writer.desc)[state.value].getSort() != Type.INT) return Optional.empty();
        var updated = flow.input(writer, state.value);
        var sum = updated;
        if (updated instanceof MethodInsnNode cap && math(cap, "min") && cap.desc.equals("(II)I")) {
            var first = flow.stack(cap, 1);
            var second = flow.stack(cap, 0);
            sum = addition(first) ? first : second;
            if (flow.invalidLimit(sum == first ? second : first)) return Optional.empty();
        }
        if (sum.getOpcode() != IADD || flow.index(sum) > flow.index(updated)) return Optional.empty();
        var updateFrame = flow.frames[flow.index(updated)];
        if (updateFrame == null || updateFrame.getStackSize() != 2) return Optional.empty();
        boolean reversed = flow.stack(sum, 0) instanceof MethodInsnNode read && read.desc.equals(READ_INT);
        if (!(flow.stack(sum, reversed ? 0 : 1) instanceof MethodInsnNode read)
                || read.getOpcode() != INVOKESTATIC || !read.desc.equals(READ_INT) || !flow.target(read)
                || !state.prefix.equals(reads.get(new Key(read))) || !flow.delta(sum, reversed))
            return Optional.empty();
        int written = flow.index(writer);
        int clamped = -1;
        for (var call : flow.calls) {
            var key = new Key(call);
            if (ambiguous.contains(key.owner)) return Optional.empty();
            if (call == writer || call == read) continue;
            var clamp = clamps.get(key);
            if (clamp != null) {
                if (clamped >= 0 || call.getOpcode() != INVOKESTATIC || !flow.target(call)
                        || flow.input(call, clamp) != updated) return Optional.empty();
                clamped = flow.index(call);
            } else if (!flow.standaloneCall(call, clamped, updated)) return Optional.empty();
        }
        if (clamped <= written || written <= flow.index(updated) || !flow.linear(flow.index(sum), clamped)
                || !flow.standaloneBody(flow.index(sum), clamped)) return Optional.empty();
        return Optional.of(new Increase(sum, reversed, updated, writer));
    }

    private boolean increase(Flow flow, AbstractInsnNode value, String prefix) {
        var sum = value;
        if (math(value, "min")) {
            var first = flow.stack(value, 1);
            var second = flow.stack(value, 0);
            sum = addition(first) ? first : second;
            if (flow.invalidLimit(first == sum ? second : first)) return false;
        }
        if (!addition(sum)) return false;
        for (int i = 0; i < 2; i++) {
            if (flow.stack(sum, i) instanceof MethodInsnNode read && read.getOpcode() == INVOKESTATIC
                    && flow.target(read) && prefix.equals(reads.get(new Key(read)))
                    && flow.increment(flow.stack(sum, 1 - i))) return true;
        }
        return false;
    }

    record Key(String owner, String name, String desc) {
        Key(MethodInsnNode call) {
            this(call.owner, call.name, call.desc);
        }
    }

    private static boolean math(AbstractInsnNode node, String name) {
        return node instanceof MethodInsnNode call && call.owner.equals("java/lang/Math") && call.name.equals(name);
    }

    record Increase(AbstractInsnNode sum, boolean reversed, AbstractInsnNode value, MethodInsnNode writer) {
    }

    private static final class Flow {
        private final MethodNode method;
        private final @Nullable Frame<SourceValue>[] frames;
        private final List<MethodInsnNode> calls = new ArrayList<>();
        private final List<JumpInsnNode> branches = new ArrayList<>();

        Flow(String owner, MethodNode method) throws AnalyzerException {
            this.method = method;
            frames = new Analyzer<>(new SourceInterpreter(ASM9) {
                @Override
                public SourceValue newParameterValue(boolean instance, int local, Type type) {
                    return new SourceValue(type.getSize(), new VarInsnNode(type.getOpcode(ILOAD), local));
                }

                @Override
                public SourceValue copyOperation(AbstractInsnNode instruction, SourceValue value) {
                    return value;
                }

                @Override
                public SourceValue unaryOperation(AbstractInsnNode instruction, SourceValue value) {
                    if (instruction.getOpcode() == CHECKCAST) return value;
                    var result = super.unaryOperation(instruction, value);
                    if (instruction.getOpcode() >= I2L && instruction.getOpcode() <= I2S) {
                        return new SourceValue(result.getSize(), value.insns);
                    }
                    return result;
                }
            }).analyze(owner, method);
            for (var instruction : method.instructions) {
                if (frames[index(instruction)] == null) continue;
                if (instruction instanceof MethodInsnNode call) calls.add(call);
                if (instruction instanceof JumpInsnNode branch) branches.add(branch);
                switch (instruction.getOpcode()) {
                    case PUTFIELD, PUTSTATIC, MONITORENTER, MONITOREXIT, TABLESWITCH, LOOKUPSWITCH ->
                            throw new AnalyzerException(instruction, "Mixed activity");
                }
            }
        }

        int index(AbstractInsnNode node) {
            return method.instructions.indexOf(node);
        }

        AbstractInsnNode stack(AbstractInsnNode instruction, int depth) {
            if (instruction == UNKNOWN) return UNKNOWN;
            var frame = frames[index(instruction)];
            if (frame == null || frame.getStackSize() <= depth) return UNKNOWN;
            var sources = frame.getStack(frame.getStackSize() - depth - 1).insns;
            return sources.size() == 1 ? sources.iterator().next() : UNKNOWN;
        }

        AbstractInsnNode input(MethodInsnNode call, int argument) {
            return stack(call, Type.getArgumentTypes(call.desc).length - argument - 1);
        }

        boolean target(MethodInsnNode call) {
            return argument(input(call, call.getOpcode() == INVOKESTATIC ? 0 : -1)) == 0;
        }

        int argument(AbstractInsnNode value) {
            if (!(value instanceof VarInsnNode parameter)) return -1;
            var types = Type.getArgumentTypes(method.desc);
            int slot = 0;
            for (int i = 0; i < types.length; i++) {
                if (slot == parameter.var) return i;
                slot += types[i].getSize();
            }
            return -1;
        }

        boolean linear(int start, int end) {
            for (var jump : branches) {
                int source = index(jump);
                int target = index(jump.label);
                if (source > start && source < end || target > start && target <= end) return false;
            }
            return true;
        }

        boolean delta(AbstractInsnNode sum, boolean reversed) {
            var frame = frames[index(sum)];
            if (frame == null || frame.getStackSize() < 2) return false;
            var sources = frame.getStack(frame.getStackSize() - (reversed ? 2 : 1)).insns;
            for (var value : sources) {
                if (argument(value) > 0 || Double.isFinite(number(value)) || increment(value)) continue;
                return false;
            }
            return !sources.isEmpty();
        }

        boolean standaloneBody(int sum, int clamped) {
            for (var node : method.instructions) {
                if (node instanceof VarInsnNode var && var.var == 0 && var.getOpcode() != ALOAD) return false;
                if (index(node) > sum && node.getOpcode() >= I2L && node.getOpcode() <= I2S) return false;
                if (node instanceof JumpInsnNode jump && (index(jump.label) <= index(jump) || index(jump) > clamped))
                    return false;
                if (node.getOpcode() >= IASTORE && node.getOpcode() <= SASTORE
                        && (node.getOpcode() != AASTORE || index(node) < clamped || stack(node, 2).getOpcode() != ANEWARRAY))
                    return false;
                if (node instanceof InvokeDynamicInsnNode || node.getOpcode() == ATHROW) return false;
            }
            return true;
        }

        boolean standaloneCall(MethodInsnNode call, int clamped, AbstractInsnNode updated) {
            if (clamped < 0) {
                if (index(call) > index(updated)) return false;
                if (call.getOpcode() == INVOKESTATIC && call.desc.equals("(" + PLAYER + ")Z") && target(call)) {
                    return branches.stream().anyMatch(branch -> (branch.getOpcode() == IFEQ || branch.getOpcode() == IFNE)
                            && stack(branch, 0) == call);
                }
                return invoke(call, "getMaxHealth", "()F") && target(call)
                        || math(call, "min") || math(call, "max") || math(call, "floor")
                        || call.owner.equals("java/lang/Integer") && call.name.equals("intValue")
                        || call.name.equals("get") && observation(call);
            }
            if (call.owner.equals("java/lang/Integer") && call.name.equals("valueOf")) return stack(call, 0) == updated;
            if (call.name.equals("sendSystemMessage") && target(call)) {
                var message = input(call, 0);
                if (message instanceof MethodInsnNode style && style.owner.startsWith("net/minecraft/network/chat/")
                        && style.name.equals("withStyle")) message = input(style, -1);
                if (!(message instanceof MethodInsnNode text) || !text.name.equals("translatable")
                        || !text.owner.equals("net/minecraft/network/chat/Component")
                        || !text.desc.startsWith("(Ljava/lang/String;[Ljava/lang/Object;)")) return false;
                for (var node : method.instructions) {
                    if (node.getOpcode() == AASTORE && stack(node, 2) == input(text, 1)
                            && stack(node, 0) instanceof MethodInsnNode box && box.owner.equals("java/lang/Integer")
                            && box.name.equals("valueOf") && stack(box, 0) == updated) return true;
                }
                return false;
            }
            return call.owner.startsWith("net/minecraft/network/chat/")
                    && (call.name.equals("translatable") || call.name.equals("withStyle"));
        }

        String readPrefix() {
            var prefix = "";
            for (var instruction : method.instructions) {
                int opcode = instruction.getOpcode();
                if (opcode < IRETURN || opcode > DRETURN || frames[index(instruction)] == null) continue;
                var result = stack(instruction, 0);
                if (number(result) == 0) continue;
                if (!(result instanceof MethodInsnNode parse) || !NUMBERS.contains(parse.owner)
                        || !parse.name.startsWith("parse") || !parse.desc.startsWith("(Ljava/lang/String;)")) return "";
                if (!(stack(parse, 0) instanceof MethodInsnNode substring) || !substring.owner.equals("java/lang/String")
                        || !substring.name.equals("substring") || !substring.desc.equals("(I)Ljava/lang/String;"))
                    return "";
                var key = tagPrefix(stack(substring, 1), substring);
                if (key.isEmpty() || !prefix.isEmpty() && !prefix.equals(key)) return "";
                var offset = stack(substring, 0);
                if (offset instanceof MethodInsnNode length && length.owner.equals("java/lang/String")
                        && length.name.equals("length") && stack(length, 0) instanceof LdcInsnNode constant
                        && constant.cst.equals(key) || number(offset) == key.length()) prefix = key;
                else return "";
            }
            return prefix;
        }

        String tagPrefix(AbstractInsnNode tag, AbstractInsnNode use) {
            if (!(tag instanceof MethodInsnNode next) || !next.owner.equals("java/util/Iterator") || !next.name.equals("next")
                    || !(stack(next, 0) instanceof MethodInsnNode iterator) || !iterator.name.equals("iterator"))
                return "";
            var collection = stack(iterator, 0);
            if (collection instanceof TypeInsnNode allocation && allocation.getOpcode() == NEW
                    && allocation.desc.equals("java/util/ArrayList")) {
                for (var call : calls) {
                    if (call.name.equals("<init>") && call.desc.equals("(Ljava/util/Collection;)V")
                            && stack(call, 1) == allocation) collection = stack(call, 0);
                }
            }
            if (!(collection instanceof MethodInsnNode tags) || !invoke(tags, "getTags", "()Ljava/util/Set;") || !target(tags)) return "";
            for (var branch : branches) {
                if (branch.getOpcode() != IFEQ || index(branch) >= index(use) || index(use) >= index(branch.label)
                        || !(stack(branch, 0) instanceof MethodInsnNode check) || !check.owner.equals("java/lang/String")
                        || !check.name.equals("startsWith") || !check.desc.equals("(Ljava/lang/String;)Z")
                        || stack(check, 1) != tag || !linear(index(branch), index(use))) continue;
                if (stack(check, 0) instanceof LdcInsnNode literal && literal.cst instanceof String key) return key;
            }
            return "";
        }

        int ceilingArgument(MethodInsnNode setter) {
            var ceiling = stack(setter, 0);
            var difference = ceiling;
            if (math(ceiling, "max")) {
                var first = stack(ceiling, 1);
                var second = stack(ceiling, 0);
                difference = number(first) >= 0 ? second : first;
            }
            if (difference.getOpcode() != FSUB && difference.getOpcode() != DSUB) return -1;
            if (!(stack(difference, 1) instanceof MethodInsnNode max) || !invoke(max, "getMaxHealth", "()F") || !target(max))
                return -1;
            for (var branch : branches) {
                if (index(branch) >= index(setter) || index(setter) >= index(branch.label) || branch.getOpcode() != IFLE)
                    continue;
                var cmp = stack(branch, 0);
                if (cmp.getOpcode() < FCMPL || cmp.getOpcode() > DCMPG || stack(cmp, 0) != ceiling) continue;
                if (stack(cmp, 1) instanceof MethodInsnNode health && invoke(health, "getHealth", "()F") && target(health)
                        && linear(index(branch), index(setter))) return argument(stack(difference, 0));
            }
            return -1;
        }

        boolean invalidLimit(AbstractInsnNode value) {
            if (math(value, "max")) value = number(stack(value, 1)) >= 0 ? stack(value, 0) : stack(value, 1);
            if (value.getOpcode() >= ISUB && value.getOpcode() <= DSUB && number(stack(value, 0)) >= 0)
                value = stack(value, 1);
            if (math(value, "floor")) value = stack(value, 0);
            if (number(value) > 0) return false;
            return !(value instanceof MethodInsnNode max) || !invoke(max, "getMaxHealth", "()F") || !target(max);
        }

        boolean increment(AbstractInsnNode value) {
            if (number(value) > 0 && Double.isFinite(number(value))) return true;
            if (value instanceof MethodInsnNode unbox && NUMBERS.contains(unbox.owner) && unbox.name.endsWith("Value"))
                value = stack(unbox, 0);
            if (value instanceof MethodInsnNode getter && getter.getOpcode() == INVOKEVIRTUAL && getter.desc.startsWith("()"))
                value = stack(getter, 0);
            return value instanceof FieldInsnNode field && field.getOpcode() == GETSTATIC;
        }

        boolean observation(MethodInsnNode call) {
            if (Type.getReturnType(call.desc).getSort() == Type.VOID) return false;
            if (NUMBERS.contains(call.owner) || call.owner.equals("java/lang/Math")) return true;
            if (call.owner.startsWith("java/") || call.owner.startsWith("net/minecraft/"))
                return QUERIES.contains(call.name);
            return call.getOpcode() == INVOKEVIRTUAL && call.desc.startsWith("()") && stack(call, 0).getOpcode() == GETSTATIC;
        }

        private boolean hitVector(MethodInsnNode call) {
            return call.getOpcode() == INVOKESTATIC && call.desc.equals(HIT.substring(0, HIT.length() - 1) + "Lnet/minecraft/world/phys/Vec3;")
                    && target(call) && argument(input(call, 1)) == 1 && argument(input(call, 2)) == 2;
        }

        private boolean relevantPayload(AbstractInsnNode allocation, int replacement, boolean nested) {
            if (!(allocation instanceof TypeInsnNode node) || node.getOpcode() != NEW) return false;
            for (var ctor : calls) {
                if (!ctor.name.equals("<init>") || input(ctor, -1) != allocation) continue;
                boolean identified = nested;
                boolean relevant = false;
                for (int i = 0; i < Type.getArgumentTypes(ctor.desc).length; i++) {
                    var value = input(ctor, i);
                    if (value instanceof MethodInsnNode id && invoke(id, "getId", "()I") && target(id))
                        identified = true;
                    if (replacement > 0 && argument(value) == replacement
                            || replacement < 0 && HIT.equals(method.desc) && (argument(value) == 2
                            || value instanceof MethodInsnNode vector && hitVector(vector))
                            || !nested && relevantPayload(value, replacement, true)) relevant = true;
                }
                return identified && relevant;
            }
            return false;
        }

        boolean permittedEffect(MethodInsnNode call, int clamped, int replacement) {
            if (call.name.equals("<init>")) return true;
            if (call.name.equals("put") && call.owner.equals("java/util/Map")) {
                return input(call, 0) instanceof MethodInsnNode uuid && invoke(uuid, "getUUID", "()Ljava/util/UUID;") && target(uuid)
                        && input(call, 1) instanceof MethodInsnNode box && box.owner.equals("java/lang/Long") && box.name.equals("valueOf")
                        && stack(box, 0) instanceof MethodInsnNode time && time.name.equals("getGameTime");
            }
            if (observation(call) || hitVector(call)) return true;
            if (call.desc.equals(SEND)) {
                return relevantPayload(input(call, 1), replacement, false);
            }
            if (clamped < 0) return false;
            if (call.owner.equals("net/minecraft/server/level/ServerLevel")
                    && (call.name.equals("playSound") || call.name.equals("sendParticles"))) return true;
            if (call.owner.startsWith("net/minecraft/network/chat/") && (call.name.equals("translatable") || call.name.equals("withStyle")))
                return true;
            if (call.name.equals("sendSystemMessage") && target(call)) return true;
            if (call.getOpcode() == INVOKESTATIC && call.desc.equals("(" + PLAYER + ")Z") && target(call)) {
                return branches.stream().anyMatch(branch -> (branch.getOpcode() == IFEQ || branch.getOpcode() == IFNE)
                        && stack(branch, 0) == call);
            }
            if (call.getOpcode() != INVOKESTATIC || !call.desc.equals("(" + PLAYER + "I)V") || !target(call))
                return false;
            for (var branch : branches) {
                if (index(branch) <= clamped || index(branch) >= index(call) || index(branch.label) <= index(call)
                        || branch.getOpcode() != IFEQ && branch.getOpcode() != IFNE) continue;
                if (stack(branch, 0) instanceof MethodInsnNode flag && index(flag) > clamped
                        && flag.desc.equals("(" + PLAYER + ")Z") && target(flag)) return true;
            }
            return false;
        }
    }
}
