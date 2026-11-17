package org.academy.internal.coremod.transform;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.Frame;
import org.objectweb.asm.tree.analysis.SourceValue;

import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

/** Recognizes float synchronized storage whose depletion controls entity removal. */
public final class SyncedShieldAnalysis {
    private static final String DATA = "net/minecraft/network/syncher/SynchedEntityData";
    private static final String ACCESSOR = "Lnet/minecraft/network/syncher/EntityDataAccessor;";
    private final Map<String, ClassNode> classes = new LinkedHashMap<>();
    private final Map<MethodKey, FieldKey> getters = new HashMap<>();
    private final Set<MethodKey> terminalMethods = new HashSet<>();
    private final Set<MethodKey> superCalls = new HashSet<>();

    private record MethodKey(String owner, String name, String descriptor) {}
    private record FieldKey(String owner, String name) {}
    private record Analysis(DeathControlFlow flow, Frame<SourceValue>[] frames) {}

    private SyncedShieldAnalysis(Map<String, byte[]> hierarchy) {
        for (var bytes : hierarchy.values()) {
            var node = new ClassNode();
            new ClassReader(bytes).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            classes.put(node.name, node);
        }
        for (var owner : classes.values()) {
            for (var method : owner.methods) {
                for (var instruction : method.instructions) {
                    if (instruction instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKESPECIAL) {
                        var target = resolve(call);
                        if (target != null) superCalls.add(target);
                    }
                }
            }
        }
    }

    /** Byte-only bridge. An empty result means no unique, proven synchronized shield storage. */
    public static Map<String, String> findStorage(Map<String, byte[]> hierarchy) {
        var analysis = new SyncedShieldAnalysis(hierarchy);
        return analysis.findStorage();
    }

    private Map<String, String> findStorage() {
        classes.values().forEach(owner -> owner.methods.forEach(method -> {
            var storage = getterStorage(method);
            if (storage != null) getters.put(new MethodKey(owner.name, method.name, method.desc), storage);
        }));
        if (getters.isEmpty()) return Map.of();
        discoverTerminalMethods();
        var depleted = new HashSet<FieldKey>();
        for (var owner : classes.values()) {
            for (var method : owner.methods) discoverDepletedStorage(owner.name, method, depleted);
        }
        if (depleted.size() != 1) return Map.of();
        var storage = depleted.iterator().next();
        return Map.of("owner", storage.owner.replace('/', '.'), "field", storage.name);
    }

    private FieldKey getterStorage(MethodNode method) {
        if ((method.access & Opcodes.ACC_STATIC) != 0 || !method.desc.equals("()F")) return null;
        var code = Arrays.stream(method.instructions.toArray()).filter(instruction -> instruction.getOpcode() >= 0).toList();
        if (code.size() != 7 || !(code.get(0) instanceof VarInsnNode self) || self.var != 0
                || self.getOpcode() != Opcodes.ALOAD) return null;
        var container = code.get(1);
        boolean readsData = container instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETFIELD
                && field.name.equals("entityData") && field.desc.equals("L" + DATA + ";")
                && (classes.containsKey(field.owner) || field.owner.equals("net/minecraft/world/entity/Entity"))
                || container instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKEVIRTUAL
                && call.name.equals("getEntityData") && call.desc.equals("()L" + DATA + ";")
                && (classes.containsKey(call.owner) || call.owner.equals("net/minecraft/world/entity/Entity"));
        if (!readsData || !(code.get(2) instanceof FieldInsnNode accessor)
                || accessor.getOpcode() != Opcodes.GETSTATIC || !accessor.desc.equals(ACCESSOR)
                || !(code.get(3) instanceof MethodInsnNode read) || !read.owner.equals(DATA)
                || !read.name.equals("get") || !read.desc.equals("(" + ACCESSOR + ")Ljava/lang/Object;")
                || !(code.get(4) instanceof TypeInsnNode cast) || cast.getOpcode() != Opcodes.CHECKCAST
                || !cast.desc.equals("java/lang/Float") || !(code.get(5) instanceof MethodInsnNode unbox)
                || !unbox.owner.equals("java/lang/Float") || !unbox.name.equals("floatValue")
                || !unbox.desc.equals("()F") || code.get(6).getOpcode() != Opcodes.FRETURN) return null;
        return new FieldKey(accessor.owner, accessor.name);
    }

    private void discoverTerminalMethods() {
        boolean changed;
        do {
            changed = false;
            for (var owner : classes.values()) {
                for (var method : owner.methods) {
                    var key = new MethodKey(owner.name, method.name, method.desc);
                    if (method.name.startsWith("<") || !method.desc.endsWith(")V")
                            || (method.access & Opcodes.ACC_STATIC) != 0 || method.instructions.size() == 0
                            || terminalMethods.contains(key)) continue;
                    try {
                        var flow = analyze(owner.name, method).flow;
                        if (flow.mustTerminate()) changed |= terminalMethods.add(key);
                    } catch (AnalyzerException ignored) {
                        // Unproven lifecycle methods cannot establish a shield-storage match.
                    }
                }
            }
        } while (changed);
    }

    private Analysis analyze(String owner, MethodNode method) throws AnalyzerException {
        var frames = new AtomicReference<Frame<SourceValue>[]>();
        var flow = new DeathControlFlow(method, instruction -> terminalCall(instruction, method, frames.get()));
        frames.set(flow.analyze(owner));
        return new Analysis(flow, frames.get());
    }

    private boolean terminalCall(AbstractInsnNode instruction, MethodNode method, Frame<SourceValue>[] frames) {
        if (!(instruction instanceof MethodInsnNode call) || !call.desc.endsWith(")V")
                || call.getOpcode() == Opcodes.INVOKESTATIC) return false;
        if (!call.owner.equals("net/minecraft/world/entity/Entity") && !classes.containsKey(call.owner)) return false;
        var frame = frames[method.instructions.indexOf(call)];
        if (frame == null) return false;
        int arguments = Type.getArgumentTypes(call.desc).length;
        var receiver = frame.getStack(frame.getStackSize() - arguments - 1);
        if (receiver.insns.size() != 1 || receiver.insns.stream().noneMatch(source -> source instanceof VarInsnNode self
                && self.getOpcode() == Opcodes.ALOAD && self.var == 0)) return false;
        var key = resolve(call);
        return key != null && terminalMethods.contains(key)
                || key == null && (call.name.equals("discard") && call.desc.equals("()V")
                || call.name.equals("kill") && call.desc.equals("(Lnet/minecraft/server/level/ServerLevel;)V"));
    }

    private static boolean onSelf(MethodInsnNode call) {
        var previous = call.getPrevious();
        while (previous != null && previous.getOpcode() < 0) previous = previous.getPrevious();
        return previous instanceof VarInsnNode self && self.getOpcode() == Opcodes.ALOAD && self.var == 0;
    }

    private MethodKey resolve(MethodInsnNode call) {
        var owner = classes.get(call.owner);
        if (owner != null && call.getOpcode() == Opcodes.INVOKEVIRTUAL) {
            boolean privateMethod = owner.methods.stream().anyMatch(method -> method.name.equals(call.name)
                    && method.desc.equals(call.desc) && (method.access & Opcodes.ACC_PRIVATE) != 0);
            var actual = classes.values().iterator().next();
            if (!privateMethod && inherits(actual, call.owner)) owner = actual;
        }
        while (owner != null) {
            for (var method : owner.methods) {
                if (method.name.equals(call.name) && method.desc.equals(call.desc))
                    return new MethodKey(owner.name, method.name, method.desc);
            }
            owner = classes.get(owner.superName);
        }
        return null;
    }

    private boolean inherits(ClassNode type, String ancestor) {
        for (var current = type; current != null; current = classes.get(current.superName)) {
            if (current.name.equals(ancestor)) return true;
        }
        return false;
    }

    private void discoverDepletedStorage(String owner, MethodNode method, Set<FieldKey> result) {
        if (method.instructions.size() == 0) return;
        var key = new MethodKey(owner, method.name, method.desc);
        if ((method.access & (Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC)) == 0 && !superCalls.contains(key)) {
            var dispatched = resolve(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, owner, method.name, method.desc, false));
            if (!key.equals(dispatched)) return;
        }
        try {
            var analysis = analyze(owner, method);
            var flow = analysis.flow;
            var frames = analysis.frames;
            for (int i = 0; i < method.instructions.size(); i++) {
                if (!(method.instructions.get(i) instanceof JumpInsnNode jump) || frames[i] == null) continue;
                int fatal = flow.fatalSuccessor(i);
                if (fatal < 0 || fatal > method.instructions.size()) continue;
                boolean fatalAtTarget = fatal == method.instructions.indexOf(jump.label);
                int opcode = jump.getOpcode();
                boolean depleted = fatalAtTarget ? opcode == Opcodes.IFLE || opcode == Opcodes.IFLT
                        : opcode == Opcodes.IFGT || opcode == Opcodes.IFGE;
                if (!depleted) continue;
                var condition = frames[i].getStack(frames[i].getStackSize() - 1);
                for (var source : condition.insns) {
                    if (source.getOpcode() != Opcodes.FCMPG && source.getOpcode() != Opcodes.FCMPL) continue;
                    var comparison = frames[method.instructions.indexOf(source)];
                    var left = comparison.getStack(comparison.getStackSize() - 2);
                    var right = comparison.getStack(comparison.getStackSize() - 1);
                    if (!zero(right)) continue;
                    var storage = storageRead(left, method, frames, new HashSet<>());
                    if (storage != null) result.add(storage);
                }
            }
        } catch (AnalyzerException ignored) {
            // Analysis failure leaves the ordinary entity damage path in charge.
        }
    }

    private FieldKey storageRead(SourceValue value, MethodNode method, Frame<SourceValue>[] frames,
                                 Set<AbstractInsnNode> visited) {
        if (value.insns.size() != 1) return null;
        var source = value.insns.iterator().next();
        if (!visited.add(source)) return null;
        if (source instanceof MethodInsnNode call && onSelf(call)) return getters.get(resolve(call));
        if (source instanceof VarInsnNode variable) {
            var frame = frames[method.instructions.indexOf(source)];
            if (variable.getOpcode() == Opcodes.FLOAD) return storageRead(frame.getLocal(variable.var), method, frames, visited);
            if (variable.getOpcode() == Opcodes.FSTORE)
                return storageRead(frame.getStack(frame.getStackSize() - 1), method, frames, visited);
        }
        return null;
    }

    private static boolean zero(SourceValue value) {
        return value.insns.size() == 1 && value.insns.stream().allMatch(source -> source.getOpcode() == Opcodes.FCONST_0
                || source instanceof LdcInsnNode constant && Float.valueOf(0).equals(constant.cst));
    }
}
