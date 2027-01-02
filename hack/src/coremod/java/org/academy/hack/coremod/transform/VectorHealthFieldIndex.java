package org.academy.hack.coremod.transform;

import org.jspecify.annotations.Nullable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.Frame;
import org.objectweb.asm.tree.analysis.SourceValue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.*;

final class VectorHealthFieldIndex {
    private static final Logger LOGGER = LoggerFactory.getLogger(VectorHealthFieldIndex.class);
    private static final Set<String> ENTITIES = Set.of("net/minecraft/world/entity/Entity",
            "net/minecraft/world/entity/LivingEntity", "net/minecraft/world/entity/player/Player",
            "net/minecraft/server/level/ServerPlayer");
    private static final FieldKey SPAWN_IMMUNITY = new FieldKey(
            "net/minecraft/server/level/ServerPlayer", "spawnInvulnerableTime", "I");
    private final Map<String, List<String>> parents = new HashMap<>();
    private final Map<MethodKey, Map<FieldKey, Integer>> readers = new HashMap<>();
    private final Map<MethodKey, Set<MethodKey>> virtualReaders = new HashMap<>();
    private final Map<String, Set<FieldKey>> fieldWrites = new HashMap<>();
    private final LinkedHashMap<String, ClassMethods> methodsByClass = new LinkedHashMap<>();
    private volatile Map<FieldKey, Integer> protectedFields = Map.of();

    private static Analysis analysis(Candidate candidate, Map<Candidate, Analysis> analyses) throws AnalyzerException {
        var known = analyses.get(candidate);
        if (known != null) return known;
        var flow = new DeathControlFlow(candidate.method);
        var result = new Analysis(flow, flow.analyze(candidate.owner));
        analyses.put(candidate, result);
        return result;
    }

    private static int inputDirection(AbstractInsnNode source, int input) {
        if (source instanceof VarInsnNode) return 1;
        return switch (source.getOpcode()) {
            case Opcodes.FADD, Opcodes.DADD -> 1;
            case Opcodes.FSUB, Opcodes.DSUB -> input == 0 ? -1 : 1;
            case Opcodes.FNEG, Opcodes.DNEG -> -1;
            default -> 0;
        };
    }

    private static void mergeDirection(Map<FieldKey, Integer> fields, FieldKey field, int direction) {
        fields.merge(field, direction, (previous, next) -> previous.equals(next) ? previous : 0);
    }

    private static @Nullable FieldKey parameter(VarInsnNode variable, MethodNode method, Frame<SourceValue> frame) {
        if (variable.getOpcode() < Opcodes.ILOAD || variable.getOpcode() > Opcodes.ALOAD
                || !frame.getLocal(variable.var).insns.isEmpty()) return null;
        return argument(method, variable.var);
    }

    private static @Nullable FieldKey argument(MethodNode method, int local) {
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

    private static List<SourceValue> inputs(AbstractInsnNode source, Frame<SourceValue> frame) {
        if (source instanceof IincInsnNode increment) return List.of(frame.getLocal(increment.var));
        if (source instanceof VarInsnNode variable) {
            if (variable.getOpcode() >= Opcodes.ILOAD && variable.getOpcode() <= Opcodes.ALOAD)
                return List.of(frame.getLocal(variable.var));
            if (variable.getOpcode() >= Opcodes.ISTORE && variable.getOpcode() <= Opcodes.ASTORE)
                return List.of(top(frame));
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
                 Opcodes.INEG, Opcodes.LNEG, Opcodes.FNEG, Opcodes.DNEG,
                 Opcodes.I2B, Opcodes.I2C, Opcodes.I2S -> 1;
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

    private static SourceValue top(Frame<SourceValue> frame) {
        return frame.getStack(frame.getStackSize() - 1);
    }

    static boolean isDeath(AbstractInsnNode instruction) {
        return instruction instanceof MethodInsnNode call && ENTITIES.contains(call.owner)
                && call.name.equals("die") && call.desc.equals("(Lnet/minecraft/world/damagesource/DamageSource;)V");
    }

    private static boolean conditional(int opcode) {
        return opcode >= Opcodes.IFEQ && opcode <= Opcodes.IF_ACMPNE;
    }

    private static int comparisonDirection(int opcode) {
        return switch (opcode) {
            case Opcodes.IFGT, Opcodes.IFGE, Opcodes.IF_ICMPGT, Opcodes.IF_ICMPGE -> 1;
            case Opcodes.IFLT, Opcodes.IFLE, Opcodes.IF_ICMPLT, Opcodes.IF_ICMPLE -> -1;
            default -> 0;
        };
    }

    private static FieldKey key(FieldInsnNode field) {
        return new FieldKey(field.owner, field.name, field.desc);
    }

    private static boolean attributeStorage(String owner) {
        return owner.startsWith("net/minecraft/world/entity/ai/attributes/");
    }

    private static boolean numeric(String descriptor) {
        return switch (descriptor) {
            case "B", "S", "C", "F", "D", "I", "J" -> true;
            default -> false;
        };
    }

    void finishStartup() {
        finish();
        VectorVitalityInstrumentation.publish(this);
        LOGGER.info("Indexed {} auxiliary vitality fields in {} writer classes",
                protectedFields.size(), targets().size());
        LOGGER.debug("Auxiliary vitality field policies {}", protectedFields);
    }

    void inspect(byte[] bytes) {
        var node = new ClassNode();
        new ClassReader(bytes).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        inspect(node);
    }

    void inspect(ClassNode node) {
        fieldWrites.remove(node.name);
        var ancestry = new ArrayList<>(node.interfaces);
        if (node.superName != null) ancestry.add(node.superName);
        parents.put(node.name, ancestry);
        if (attributeStorage(node.name)) return;
        var deathCandidates = new ArrayList<Candidate>();
        var queries = new ArrayList<Candidate>();
        for (var method : node.methods) {
            boolean death = false;
            for (var instruction : method.instructions) {
                if (instruction instanceof FieldInsnNode field && field.getOpcode() == Opcodes.PUTFIELD
                        && numeric(field.desc))
                    fieldWrites.computeIfAbsent(node.name, ignored -> new HashSet<>()).add(key(field));
                if (isDeath(instruction)) death = true;
            }
            var returnType = Type.getReturnType(method.desc).getDescriptor();
            boolean query = numeric(returnType) || returnType.equals("Z");
            if (death || query) {
                var candidate = new Candidate(node.name, method);
                if (death) deathCandidates.add(candidate);
                if (query) queries.add(candidate);
            }
        }
        if (deathCandidates.isEmpty() && queries.isEmpty()) {
            methodsByClass.remove(node.name);
        } else {
            methodsByClass.putLast(node.name, new ClassMethods(List.copyOf(deathCandidates), List.copyOf(queries)));
        }
    }

    void finish() {
        var analyses = new HashMap<Candidate, Analysis>();
        readers.clear();
        var queries = methodsByClass.values().stream().flatMap(methods -> methods.queries.stream()).toList();
        indexVirtualReaders(queries);
        var required = requiredQueries(queries);
        boolean changed;
        do {
            changed = false;
            for (var query : required) {
                if (query.method.instructions.size() > 0) changed |= summarize(query, analyses);
            }
        } while (changed);
        var policies = new HashMap<FieldKey, Integer>();
        for (var methods : methodsByClass.values()) {
            for (var candidate : methods.deathCandidates) analyze(candidate, policies, analyses);
        }
        for (var query : queries) {
            if (isLifeCheck(query)) analyze(query, policies, analyses);
        }
        policies.keySet().removeIf(field -> field.owner.equals("@argument"));
        policies.remove(SPAWN_IMMUNITY);
        protectedFields = Map.copyOf(policies);
        readers.clear();
        virtualReaders.clear();
    }

    private boolean isLifeCheck(Candidate query) {
        var method = query.method;
        return method.instructions.size() > 0 && method.desc.equals("()Z")
                && (method.name.equals("isAlive") || method.name.equals("isDeadOrDying"))
                && entityType(query.owner, new HashSet<>());
    }

    private List<Candidate> requiredQueries(List<Candidate> queries) {
        var byKey = new HashMap<MethodKey, Candidate>();
        var pending = new ArrayDeque<Candidate>();
        for (var methods : methodsByClass.values()) pending.addAll(methods.deathCandidates);
        for (var query : queries) {
            byKey.put(new MethodKey(query.owner, query.method.name, query.method.desc), query);
            if (isLifeCheck(query)) pending.add(query);
        }
        var required = new HashSet<Candidate>();
        while (!pending.isEmpty()) {
            for (var instruction : pending.remove().method.instructions) {
                if (!(instruction instanceof MethodInsnNode call)) continue;
                var target = byKey.get(readerKey(call));
                if (target != null && required.add(target)) pending.add(target);
            }
        }
        return queries.stream().filter(required::contains).toList();
    }

    private void indexVirtualReaders(List<Candidate> queries) {
        virtualReaders.clear();
        for (var query : queries) {
            var method = query.method;
            if ((method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) == 0)
                virtualReaders.put(new MethodKey(query.owner, method.name, method.desc), new HashSet<>());
        }
        for (var query : queries) {
            var method = query.method;
            if ((method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE | Opcodes.ACC_ABSTRACT)) != 0) continue;
            var implementation = new MethodKey(query.owner, method.name, method.desc);
            var pending = new ArrayDeque<String>();
            var visited = new HashSet<String>();
            pending.add(query.owner);
            while (!pending.isEmpty()) {
                var owner = pending.remove();
                if (!visited.add(owner)) continue;
                var targets = virtualReaders.get(new MethodKey(owner, method.name, method.desc));
                if (targets != null) targets.add(implementation);
                pending.addAll(parents.getOrDefault(owner, List.of()));
            }
        }
    }

    Set<String> targets() {
        var result = new HashSet<String>();
        fieldWrites.forEach((owner, fields) -> {
            if (!Collections.disjoint(fields, protectedFields.keySet())) result.add(owner);
        });
        return Set.copyOf(result);
    }

    boolean protects(FieldInsnNode field) {
        return protectedFields.containsKey(key(field));
    }

    int direction(FieldInsnNode field) {
        return protectedFields.getOrDefault(key(field), 0);
    }

    Map<FieldKey, Integer> policies() {
        return protectedFields;
    }

    Set<String> knownTypes() {
        return Set.copyOf(parents.keySet());
    }

    VectorHealthFieldIndex copy() {
        var result = new VectorHealthFieldIndex();
        result.parents.putAll(parents);
        result.methodsByClass.putAll(methodsByClass);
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
            var fields = new HashMap<FieldKey, Integer>();
            for (int i = 0; i < method.instructions.size(); i++) {
                var frame = frames[i];
                if (frame == null) continue;
                int opcode = method.instructions.get(i).getOpcode();
                if (opcode >= Opcodes.IRETURN && opcode <= Opcodes.DRETURN)
                    collectOrigins(top(frame), booleanResult ? 0 : 1, method, frames, new HashSet<>(), fields);
                if (booleanResult && conditional(opcode) && flow.fatalSuccessor(i) >= 0) {
                    collectOrigins(top(frame), 0, method, frames, new HashSet<>(), fields);
                    if (opcode >= Opcodes.IF_ICMPEQ)
                        collectOrigins(frame.getStack(frame.getStackSize() - 2), 0, method, frames, new HashSet<>(), fields);
                }
            }
            if (fields.isEmpty()) return false;
            var key = new MethodKey(candidate.owner, method.name, method.desc);
            var known = readers.get(key);
            if (known != null) {
                known.forEach((field, direction) -> mergeDirection(fields, field, direction));
                if (known.equals(fields)) return false;
            }
            readers.put(key, fields);
            return true;
        } catch (AnalyzerException error) {
            return false;
        }
    }

    private boolean entityType(String type, Set<String> visited) {
        if (ENTITIES.contains(type)) return true;
        if (!visited.add(type)) return false;
        return parents.getOrDefault(type, List.of()).stream().anyMatch(parent -> entityType(parent, visited));
    }

    private void collectOrigins(SourceValue value, int direction, MethodNode method, @Nullable Frame<SourceValue>[] frames,
                                Set<OriginVisit> visited, Map<FieldKey, Integer> result) {
        for (var source : value.insns) {
            if (!visited.add(new OriginVisit(source, direction))) continue;
            var frame = frames[method.instructions.indexOf(source)];
            if (frame == null) continue;
            if (source instanceof VarInsnNode variable) {
                var argument = parameter(variable, method, frame);
                if (argument != null) {
                    mergeDirection(result, argument, direction);
                    continue;
                }
            }
            if (source instanceof IincInsnNode increment
                    && frame.getLocal(increment.var).insns.isEmpty()) {
                var argument = argument(method, increment.var);
                if (argument != null) {
                    mergeDirection(result, argument, 0);
                    continue;
                }
            }
            if (source instanceof FieldInsnNode field && source.getOpcode() == Opcodes.GETFIELD && numeric(field.desc)) {
                if (!attributeStorage(field.owner)) mergeDirection(result, key(field), direction);
                continue;
            }
            if (source instanceof MethodInsnNode call) {
                var summary = reader(call);
                if (!summary.isEmpty()) {
                    int arguments = Type.getArgumentTypes(call.desc).length;
                    summary.forEach((field, sign) -> {
                        if (field.owner.equals("@argument")) {
                            int argument = Integer.parseInt(field.name);
                            collectOrigins(frame.getStack(frame.getStackSize() - arguments + argument),
                                    direction * sign, method, frames, visited, result);
                        } else {
                            mergeDirection(result, field, direction * sign);
                        }
                    });
                    continue;
                }
            }
            var inputs = inputs(source, frame);
            for (int i = 0; i < inputs.size(); i++)
                collectOrigins(inputs.get(i), direction * inputDirection(source, i), method, frames, visited, result);
        }
    }

    private Map<FieldKey, Integer> reader(MethodInsnNode call) {
        var key = readerKey(call);
        return key == null ? Map.of() : readers.getOrDefault(key, Map.of());
    }

    private @Nullable MethodKey readerKey(MethodInsnNode call) {
        var method = new MethodKey(call.owner, call.name, call.desc);
        if (call.getOpcode() == Opcodes.INVOKEVIRTUAL || call.getOpcode() == Opcodes.INVOKEINTERFACE) {
            var candidates = virtualReaders.get(method);
            if (candidates != null) {
                if (candidates.size() != 1) return null;
                method = candidates.iterator().next();
            }
        }
        return method;
    }

    private void collectCondition(SourceValue value, int direction, MethodNode method, @Nullable Frame<SourceValue>[] frames,
                                  Map<FieldKey, Integer> policies) {
        for (var source : value.insns) {
            if (source.getOpcode() >= Opcodes.LCMP && source.getOpcode() <= Opcodes.DCMPG) {
                var comparison = frames[method.instructions.indexOf(source)];
                if (comparison == null) continue;
                collectCondition(comparison.getStack(comparison.getStackSize() - 2), direction, method, frames, policies);
                collectCondition(top(comparison), -direction, method, frames, policies);
            } else
                collectOrigins(new SourceValue(value.getSize(), source), direction, method, frames, new HashSet<>(), policies);
        }
    }

    record FieldKey(String owner, String name, String descriptor) {
    }

    private record MethodKey(String owner, String name, String descriptor) {
    }

    private record Candidate(String owner, MethodNode method) {
    }

    private record ClassMethods(List<Candidate> deathCandidates, List<Candidate> queries) {
    }

    private record Analysis(DeathControlFlow flow, @Nullable Frame<SourceValue>[] frames) {
    }

    private record OriginVisit(AbstractInsnNode instruction, int direction) {
    }
}
