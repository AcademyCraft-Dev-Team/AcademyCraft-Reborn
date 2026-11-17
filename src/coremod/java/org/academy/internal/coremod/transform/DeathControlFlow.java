package org.academy.internal.coremod.transform;

import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.Frame;
import org.objectweb.asm.tree.analysis.SourceInterpreter;
import org.objectweb.asm.tree.analysis.SourceValue;

import java.util.*;
import java.util.function.Predicate;

/** Separates death-controlling branches from branches which reconverge before a shared death. */
final class DeathControlFlow {
    private final MethodNode method;
    private final Predicate<AbstractInsnNode> terminal;
    private final List<Set<Integer>> successors = new ArrayList<>();
    private BitSet[] postDominators;
    private final BitSet returnOutcomes = new BitSet();
    private final Map<Integer, Integer> fatalSuccessors = new HashMap<>();
    private int booleanOutcome = -2;

    DeathControlFlow(MethodNode method) {
        this(method, VectorHealthFieldIndex::isDeath);
    }

    DeathControlFlow(MethodNode method, Predicate<AbstractInsnNode> terminal) {
        this.method = method;
        this.terminal = terminal;
        for (int i = 0; i <= method.instructions.size(); i++) successors.add(new HashSet<>());
    }

    Frame<SourceValue>[] analyze(String owner) throws AnalyzerException {
        var frames = new Analyzer<>(new SourceInterpreter()) {
            @Override protected void newControlFlowEdge(int from, int to) { successors.get(from).add(to); }
            @Override protected boolean newControlFlowExceptionEdge(int from, int to) {
                successors.get(from).add(to);
                return true;
            }
        }.analyze(owner, method);
        int exit = method.instructions.size();
        var reachable = new BitSet(exit + 1);
        reachable.set(exit);
        for (int i = 0; i < exit; i++) if (frames[i] != null) {
            reachable.set(i);
            if (successors.get(i).isEmpty()) successors.get(i).add(exit);
        }
        postDominators = new BitSet[exit + 1];
        for (int i = 0; i <= exit; i++) postDominators[i] = (BitSet) reachable.clone();
        postDominators[exit].clear();
        postDominators[exit].set(exit);
        boolean changed;
        do {
            changed = false;
            for (int i = exit - 1; i >= 0; i--) {
                if (!reachable.get(i)) continue;
                var next = (BitSet) reachable.clone();
                for (int successor : successors.get(i)) next.and(postDominators[successor]);
                next.set(i);
                if (!next.equals(postDominators[i])) { postDominators[i] = next; changed = true; }
            }
        } while (changed);
        return frames;
    }

    int fatalSuccessor(int branch) {
        var known = fatalSuccessors.get(branch);
        if (known != null) return known;
        int result = findFatalSuccessor(branch);
        fatalSuccessors.put(branch, result);
        return result;
    }

    private int findFatalSuccessor(int branch) {
        if (successors.get(branch).size() < 2) return -1;
        int join = method.instructions.size();
        int nearestSize = -1;
        for (int candidate = postDominators[branch].nextSetBit(0); candidate >= 0;
             candidate = postDominators[branch].nextSetBit(candidate + 1)) {
            if (candidate != branch && postDominators[candidate].cardinality() > nearestSize) {
                nearestSize = postDominators[candidate].cardinality();
                join = candidate;
            }
        }
        var possible = new ArrayList<Integer>();
        var certain = new ArrayList<Integer>();
        var mustDie = mustReachDeath(join);
        for (int successor : successors.get(branch)) {
            if (reachesDeath(successor, join)) possible.add(successor);
            if (mustDie.get(successor)) certain.add(successor);
        }
        if (certain.size() == successors.get(branch).size() || possible.isEmpty()) return -1;
        if (certain.size() == 1) return certain.getFirst();
        if (possible.size() == 1) return possible.getFirst();
        return method.instructions.size() + 1;
    }

    private BitSet mustReachDeath(int join) {
        var result = new BitSet(method.instructions.size());
        for (int i = 0; i < method.instructions.size(); i++)
            if (i != join && death(i)) result.set(i);
        boolean changed;
        do {
            changed = false;
            for (int i = method.instructions.size() - 1; i >= 0; i--) {
                if (i == join || result.get(i) || successors.get(i).isEmpty()) continue;
                if (successors.get(i).stream().allMatch(result::get)) { result.set(i); changed = true; }
            }
        } while (changed);
        return result;
    }

    boolean mustTerminate() {
        return mustReachDeath(-1).get(0);
    }

    void markBooleanOutcome(int value) {
        if (booleanOutcome == value) return;
        booleanOutcome = value;
        returnOutcomes.clear();
        fatalSuccessors.clear();
        if (value < 0) return;
        for (int i = 0; i < method.instructions.size(); i++) {
            var instruction = method.instructions.get(i);
            if (instruction.getOpcode() == Opcodes.ICONST_0 + value
                    && returnsConstant(instruction.getNext(), new HashSet<>())) returnOutcomes.set(i);
        }
    }

    private static boolean returnsConstant(AbstractInsnNode instruction, Set<AbstractInsnNode> visited) {
        while (instruction != null && visited.add(instruction)) {
            int opcode = instruction.getOpcode();
            if (opcode == Opcodes.IRETURN) return true;
            if (opcode == Opcodes.GOTO) instruction = ((JumpInsnNode) instruction).label;
            else if (opcode < 0 || opcode == Opcodes.NOP) instruction = instruction.getNext();
            else return false;
        }
        return false;
    }

    private boolean reachesDeath(int start, int join) {
        var pending = new ArrayDeque<Integer>();
        var visited = new BitSet();
        pending.add(start);
        while (!pending.isEmpty()) {
            int current = pending.remove();
            if (current == join || current >= method.instructions.size() || visited.get(current)) continue;
            visited.set(current);
            if (death(current)) return true;
            pending.addAll(successors.get(current));
        }
        return false;
    }

    private boolean death(int instruction) {
        return returnOutcomes.get(instruction) || terminal.test(method.instructions.get(instruction));
    }
}
