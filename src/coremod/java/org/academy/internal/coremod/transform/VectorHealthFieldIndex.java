package org.academy.internal.coremod.transform;

import net.neoforged.fml.loading.FMLLoader;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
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

/** Finds numeric state controlling death through control dependence and value provenance. */
final class VectorHealthFieldIndex {
    private static final Logger LOGGER = LoggerFactory.getLogger(VectorHealthFieldIndex.class);
    private static final Set<String> ENTITIES = Set.of("net/minecraft/world/entity/Entity",
            "net/minecraft/world/entity/LivingEntity", "net/minecraft/world/entity/player/Player",
            "net/minecraft/server/level/ServerPlayer");
    record FieldKey(String owner, String name, String descriptor) {}
    private record MethodKey(String owner, String name, String descriptor) {}
    private record Candidate(String owner, MethodNode method) {}
    private record Analysis(DeathControlFlow flow, Frame<SourceValue>[] frames) {}
    private record Accessor(String owner, String name, String descriptor, FieldKey field) {}
    private final Map<String, List<String>> parents = new HashMap<>();
    private final List<Accessor> accessors = new ArrayList<>();
    private final Map<MethodKey, Set<FieldKey>> readers = new HashMap<>();
    private final Set<MethodKey> simpleReaders = new HashSet<>();
    private final Set<MethodKey> ambiguousReaders = new HashSet<>();
    private final Map<String, Set<FieldKey>> fieldWrites = new HashMap<>();
    private final List<Candidate> candidates = new ArrayList<>();
    private final List<Candidate> queries = new ArrayList<>();
    private volatile Map<FieldKey, Integer> protectedFields = Map.of();

    static VectorHealthFieldIndex load() {
        var index = new VectorHealthFieldIndex();
        for (var file : FMLLoader.getCurrent().getLoadingModList().getModFiles()) {
            file.getFile().getContents().visitContent((path, resource) -> {
                if (!path.endsWith(".class")) return;
                try { index.inspect(resource.readAllBytes()); }
                catch (java.io.IOException | IllegalArgumentException error) {
                    LOGGER.warn("Could not inspect auxiliary vitality dataflow in {}", path, error);
                }
            });
        }
        index.finish();
        VectorVitalityInstrumentation.publish(index);
        LOGGER.info("Indexed {} auxiliary vitality fields in {} writer classes",
                index.protectedFields.size(), index.targets().size());
        LOGGER.debug("Auxiliary vitality field policies {}", index.protectedFields);
        return index;
    }

    void inspect(byte[] bytes) {
        var node = new ClassNode();
        new ClassReader(bytes).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        accessors.removeIf(accessor -> accessor.owner.equals(node.name));
        candidates.removeIf(candidate -> candidate.owner.equals(node.name));
        queries.removeIf(candidate -> candidate.owner.equals(node.name));
        fieldWrites.remove(node.name);
        var ancestry = new ArrayList<>(node.interfaces);
        if (node.superName != null) ancestry.add(node.superName);
        parents.put(node.name, ancestry);
        for (var method : node.methods) {
            var code = Arrays.stream(method.instructions.toArray()).filter(insn -> insn.getOpcode() >= 0).toList();
            if ((method.access & Opcodes.ACC_STATIC) == 0) {
                if (code.size() == 3 && code.get(0) instanceof VarInsnNode self
                        && self.getOpcode() == Opcodes.ALOAD && self.var == 0
                        && code.get(1) instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETFIELD
                        && numeric(field.desc) && method.desc.equals("()" + field.desc)
                        && code.get(2).getOpcode() == Type.getType(field.desc).getOpcode(Opcodes.IRETURN)) {
                    accessors.add(new Accessor(node.name, method.name, method.desc, key(field)));
                }
            }
            boolean death = false;
            for (var instruction : method.instructions) {
                if (instruction instanceof FieldInsnNode field && field.getOpcode() == Opcodes.PUTFIELD
                        && numeric(field.desc)) fieldWrites.computeIfAbsent(node.name, ignored -> new HashSet<>()).add(key(field));
                if (isDeath(instruction)) death = true;
            }
            if (death) candidates.add(new Candidate(node.name, method));
            if (method.instructions.size() > 0 && (numeric(Type.getReturnType(method.desc).getDescriptor())
                    || Type.getReturnType(method.desc).getDescriptor().equals("Z")))
                queries.add(new Candidate(node.name, method));
        }
    }

    void finish() {
        var analyses = new HashMap<Candidate, Analysis>();
        readers.clear();
        simpleReaders.clear();
        ambiguousReaders.clear();
        for (var accessor : accessors) {
            var pending = new ArrayDeque<String>();
            var visited = new HashSet<String>();
            pending.add(accessor.owner);
            while (!pending.isEmpty()) {
                var owner = pending.remove();
                if (!visited.add(owner)) continue;
                readers.computeIfAbsent(new MethodKey(owner, accessor.name, accessor.descriptor), ignored -> new HashSet<>())
                        .add(accessor.field);
                pending.addAll(parents.getOrDefault(owner, List.of()));
            }
        }
        readers.forEach((method, fields) -> {
            if (fields.size() == 1) simpleReaders.add(method);
            else ambiguousReaders.add(method);
        });
        boolean changed;
        do {
            changed = false;
            for (var query : queries) changed |= summarize(query, analyses);
        } while (changed);
        var policies = new HashMap<FieldKey, Integer>();
        for (var candidate : candidates) analyze(candidate, policies, analyses);
        for (var query : queries) {
            if (entityType(query.owner, new HashSet<>()) && query.method.desc.equals("()Z")
                    && (query.method.name.equals("isAlive") || query.method.name.equals("isDeadOrDying")))
                analyze(query, policies, analyses);
        }
        policies.keySet().removeIf(field -> field.owner.equals("@argument"));
        protectedFields = Map.copyOf(policies);
    }

    Set<String> targets() {
        var result = new HashSet<String>();
        fieldWrites.forEach((owner, fields) -> {
            if (!Collections.disjoint(fields, protectedFields.keySet())) result.add(owner);
        });
        return Set.copyOf(result);
    }

    boolean protects(FieldInsnNode field) { return protectedFields.containsKey(key(field)); }
    int direction(FieldInsnNode field) { return protectedFields.getOrDefault(key(field), 0); }
    Map<FieldKey, Integer> policies() { return protectedFields; }
    Set<String> knownTypes() { return Set.copyOf(parents.keySet()); }

    VectorHealthFieldIndex copy() {
        var result = new VectorHealthFieldIndex();
        result.parents.putAll(parents);
        result.accessors.addAll(accessors);
        result.candidates.addAll(candidates);
        result.queries.addAll(queries);
        fieldWrites.forEach((owner, fields) -> result.fieldWrites.put(owner, new HashSet<>(fields)));
        result.protectedFields = protectedFields;
        return result;
    }

    private void analyze(Candidate candidate, Map<FieldKey, Integer> policies, Map<Candidate, Analysis> analyses) {
        var method = candidate.method;
        try {
            var analysis = analysis(candidate, analyses);
            var flow = analysis.flow;
            var frames = analysis.frames;
            flow.markBooleanOutcome(-1);
            if (method.desc.equals("()Z") && entityType(candidate.owner, new HashSet<>())) {
                if (method.name.equals("isAlive")) flow.markBooleanOutcome(0);
                if (method.name.equals("isDeadOrDying")) flow.markBooleanOutcome(1);
            }
            for (int i = 0; i < method.instructions.size(); i++) {
                var instruction = method.instructions.get(i);
                var frame = frames[i];
                if (frame == null) continue;
                if (instruction instanceof JumpInsnNode jump && conditional(jump.getOpcode())) {
                    int fatal = flow.fatalSuccessor(i);
                    if (fatal < 0) continue;
                    int sign = comparisonDirection(jump.getOpcode());
                    if (fatal != method.instructions.indexOf(jump.label)) sign = -sign;
                    if (fatal >= method.instructions.size()) sign = 0;
                    int operands = jump.getOpcode() >= Opcodes.IF_ICMPEQ ? 2 : 1;
                    for (int offset = 0; offset < operands; offset++) {
                        var value = frame.getStack(frame.getStackSize() - 1 - offset);
                        int direction = operands == 2 && offset == 0 ? -sign : sign;
                        collectCondition(value, direction, method, frames, policies);
                    }
                } else if (instruction instanceof TableSwitchInsnNode || instruction instanceof LookupSwitchInsnNode) {
                    if (flow.fatalSuccessor(i) >= 0)
                        collectCondition(top(frame), 0, method, frames, policies);
                }
            }
        } catch (AnalyzerException error) {
            LOGGER.debug("Skipped unproven auxiliary vitality flow in {}.{}", candidate.owner, method.name, error);
        }
    }

    private boolean summarize(Candidate candidate, Map<Candidate, Analysis> analyses) {
        var method = candidate.method;
        try {
            var analysis = analysis(candidate, analyses);
            var flow = analysis.flow;
            var frames = analysis.frames;
            boolean booleanResult = Type.getReturnType(method.desc).getDescriptor().equals("Z");
            flow.markBooleanOutcome(booleanResult ? 1 : -1);
            var fields = new HashSet<FieldKey>();
            for (int i = 0; i < method.instructions.size(); i++) {
                var frame = frames[i];
                if (frame == null) continue;
                int opcode = method.instructions.get(i).getOpcode();
                if (opcode >= Opcodes.IRETURN && opcode <= Opcodes.DRETURN)
                    fields.addAll(origins(top(frame), method, frames, new HashSet<>()));
                if (booleanResult && conditional(opcode) && flow.fatalSuccessor(i) >= 0) {
                    fields.addAll(origins(top(frame), method, frames, new HashSet<>()));
                    if (opcode >= Opcodes.IF_ICMPEQ)
                        fields.addAll(origins(frame.getStack(frame.getStackSize() - 2), method, frames, new HashSet<>()));
                }
            }
            if (fields.isEmpty()) return false;
            var key = new MethodKey(candidate.owner, method.name, method.desc);
            return readers.computeIfAbsent(key, ignored -> new HashSet<>()).addAll(fields);
        } catch (AnalyzerException error) {
            return false;
        }
    }

    private static Analysis analysis(Candidate candidate, Map<Candidate, Analysis> analyses) throws AnalyzerException {
        var known = analyses.get(candidate);
        if (known != null) return known;
        var flow = new DeathControlFlow(candidate.method);
        var result = new Analysis(flow, flow.analyze(candidate.owner));
        analyses.put(candidate, result);
        return result;
    }

    private boolean entityType(String type, Set<String> visited) {
        if (ENTITIES.contains(type)) return true;
        if (!visited.add(type)) return false;
        return parents.getOrDefault(type, List.of()).stream().anyMatch(parent -> entityType(parent, visited));
    }

    private Set<FieldKey> origins(SourceValue value, MethodNode method, Frame<SourceValue>[] frames,
                                  Set<AbstractInsnNode> visited) {
        var result = new HashSet<FieldKey>();
        for (var source : value.insns) {
            if (!visited.add(source)) continue;
            if (source instanceof VarInsnNode variable) {
                var argument = parameter(variable, method, frames);
                if (argument != null) { result.add(argument); continue; }
            }
            if (source instanceof IincInsnNode increment
                    && frames[method.instructions.indexOf(source)].getLocal(increment.var).insns.isEmpty()) {
                var argument = argument(method, increment.var);
                if (argument != null) { result.add(argument); continue; }
            }
            if (source instanceof FieldInsnNode field && source.getOpcode() == Opcodes.GETFIELD && numeric(field.desc))
                result.add(key(field));
            else if (source instanceof MethodInsnNode call && readers.containsKey(new MethodKey(call.owner, call.name, call.desc))) {
                var called = new MethodKey(call.owner, call.name, call.desc);
                if (!ambiguousReaders.contains(called)) {
                    var frame = frames[method.instructions.indexOf(source)];
                    int arguments = Type.getArgumentTypes(call.desc).length;
                    for (var field : readers.get(called)) {
                        if (field.owner.equals("@argument")) {
                            int argument = Integer.parseInt(field.name);
                            result.addAll(origins(frame.getStack(frame.getStackSize() - arguments + argument),
                                    method, frames, visited));
                        } else result.add(field);
                    }
                }
            } else for (var input : inputs(source, method, frames)) result.addAll(origins(input, method, frames, visited));
        }
        return result;
    }

    private static FieldKey parameter(VarInsnNode variable, MethodNode method, Frame<SourceValue>[] frames) {
        if (variable.getOpcode() < Opcodes.ILOAD || variable.getOpcode() > Opcodes.ALOAD
                || !frames[method.instructions.indexOf(variable)].getLocal(variable.var).insns.isEmpty()) return null;
        return argument(method, variable.var);
    }

    private static FieldKey argument(MethodNode method, int local) {
        int slot = (method.access & Opcodes.ACC_STATIC) == 0 ? 1 : 0;
        var arguments = Type.getArgumentTypes(method.desc);
        for (int i = 0; i < arguments.length; i++) {
            var type = arguments[i];
            if (slot == local && (numeric(type.getDescriptor()) || type.getDescriptor().equals("Z")))
                return new FieldKey("@argument", Integer.toString(i), type.getDescriptor());
            slot += type.getSize();
        }
        return null;
    }

    private void collectCondition(SourceValue value, int direction, MethodNode method, Frame<SourceValue>[] frames,
                                  Map<FieldKey, Integer> policies) {
        for (var source : value.insns) {
            if (source.getOpcode() >= Opcodes.LCMP && source.getOpcode() <= Opcodes.DCMPG) {
                var comparison = frames[method.instructions.indexOf(source)];
                collectCondition(comparison.getStack(comparison.getStackSize() - 2), direction, method, frames, policies);
                collectCondition(top(comparison), -direction, method, frames, policies);
            } else {
                boolean direct = source instanceof FieldInsnNode || source instanceof MethodInsnNode call
                        && simpleReaders.contains(new MethodKey(call.owner, call.name, call.desc));
                int provenDirection = direct ? direction : 0;
                for (var field : origins(new SourceValue(value.getSize(), source), method, frames, new HashSet<>()))
                    policies.merge(field, provenDirection, (previous, next) -> previous.equals(next) ? previous : 0);
            }
        }
    }

    private static List<SourceValue> inputs(AbstractInsnNode source, MethodNode method, Frame<SourceValue>[] frames) {
        var frame = frames[method.instructions.indexOf(source)];
        if (frame == null) return List.of();
        if (source instanceof IincInsnNode increment) return List.of(frame.getLocal(increment.var));
        if (source instanceof VarInsnNode variable) {
            if (variable.getOpcode() >= Opcodes.ILOAD && variable.getOpcode() <= Opcodes.ALOAD)
                return List.of(frame.getLocal(variable.var));
            if (variable.getOpcode() >= Opcodes.ISTORE && variable.getOpcode() <= Opcodes.ASTORE) return List.of(top(frame));
        }
        int count = switch (source.getOpcode()) {
            case Opcodes.IADD, Opcodes.LADD, Opcodes.FADD, Opcodes.DADD,
                    Opcodes.ISUB, Opcodes.LSUB, Opcodes.FSUB, Opcodes.DSUB,
                    Opcodes.IMUL, Opcodes.LMUL, Opcodes.FMUL, Opcodes.DMUL,
                    Opcodes.IDIV, Opcodes.LDIV, Opcodes.FDIV, Opcodes.DDIV,
                    Opcodes.IREM, Opcodes.LREM, Opcodes.FREM, Opcodes.DREM,
                    Opcodes.IAND, Opcodes.LAND, Opcodes.IOR, Opcodes.LOR, Opcodes.IXOR, Opcodes.LXOR,
                    Opcodes.ISHL, Opcodes.LSHL, Opcodes.ISHR, Opcodes.LSHR, Opcodes.IUSHR, Opcodes.LUSHR,
                    Opcodes.LCMP, Opcodes.FCMPL, Opcodes.FCMPG, Opcodes.DCMPL, Opcodes.DCMPG -> 2;
            case Opcodes.I2D, Opcodes.I2F, Opcodes.I2L, Opcodes.L2D, Opcodes.L2F, Opcodes.L2I,
                    Opcodes.F2D, Opcodes.F2I, Opcodes.F2L, Opcodes.D2F, Opcodes.D2I, Opcodes.D2L,
                    Opcodes.INEG, Opcodes.LNEG, Opcodes.FNEG, Opcodes.DNEG -> 1;
            case Opcodes.I2B, Opcodes.I2C, Opcodes.I2S -> 1;
            default -> 0;
        };
        if (source instanceof MethodInsnNode call && call.owner.equals("java/lang/Math")
                && (call.name.equals("max") || call.name.equals("min"))) count = 2;
        if (source instanceof MethodInsnNode call && call.owner.equals("java/lang/Math")
                && call.name.equals("abs")) count = 1;
        var result = new ArrayList<SourceValue>();
        for (int offset = 1; offset <= count; offset++) result.add(frame.getStack(frame.getStackSize() - offset));
        return result;
    }

    private static SourceValue top(Frame<SourceValue> frame) { return frame.getStack(frame.getStackSize() - 1); }
    static boolean isDeath(AbstractInsnNode instruction) {
        return instruction instanceof MethodInsnNode call && ENTITIES.contains(call.owner)
                && call.name.equals("die") && call.desc.equals("(Lnet/minecraft/world/damagesource/DamageSource;)V");
    }
    private static boolean conditional(int opcode) { return opcode >= Opcodes.IFEQ && opcode <= Opcodes.IF_ACMPNE; }
    private static int comparisonDirection(int opcode) {
        return switch (opcode) {
            case Opcodes.IFGT, Opcodes.IFGE, Opcodes.IF_ICMPGT, Opcodes.IF_ICMPGE -> 1;
            case Opcodes.IFLT, Opcodes.IFLE, Opcodes.IF_ICMPLT, Opcodes.IF_ICMPLE -> -1;
            default -> 0;
        };
    }
    private static FieldKey key(FieldInsnNode field) { return new FieldKey(field.owner, field.name, field.desc); }
    private static boolean numeric(String descriptor) { return Set.of("B", "S", "C", "F", "D", "I", "J").contains(descriptor); }
}
