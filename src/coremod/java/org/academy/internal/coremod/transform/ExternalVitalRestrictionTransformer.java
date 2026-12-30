package org.academy.internal.coremod.transform;

import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicVerifier;
import org.objectweb.asm.tree.analysis.SourceInterpreter;
import org.objectweb.asm.tree.analysis.SourceValue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashSet;
import java.util.Set;

import static org.objectweb.asm.Opcodes.*;

final class ExternalVitalRestrictionTransformer {
    private static final Logger LOGGER = LoggerFactory.getLogger(ExternalVitalRestrictionTransformer.class);
    private static final String SCOPE = "org/academy/internal/common/ability/accelerator/reflection/VectorAttackScope";
    private static final String CLIENT = "org/academy/internal/client/ability/VectorReflectionClientRuntime";
    private static final String GRAPHICS = "(Lnet/minecraft/client/gui/GuiGraphicsExtractor;";

    private ExternalVitalRestrictionTransformer() {}

    static int apply(ClassNode owner, ExternalVitalFlowIndex index) {
        if (!index.target(owner.name)) return 0;
        var overlays = new HashSet<String>();
        var fields = new HashSet<String>();
        for (var method : owner.methods) {
            if (method.desc.startsWith(GRAPHICS)) {
                for (var node : method.instructions) {
                    if (node instanceof MethodInsnNode call && call.owner.equals(owner.name) && call.getOpcode() == INVOKESTATIC
                            && call.desc.equals("(III)I")) overlays.add(call.name);
                }
            }
            var amount = index.hud().amount(owner.name, method);
            if (amount.isEmpty() || shouldSkip(method)) continue;
            try {
                collectRestrictions(owner.name, method, amount.get(), fields);
            } catch (AnalyzerException | RuntimeException | LinkageError failure) {
                LOGGER.debug("Unverified external HUD state {}.{}", owner.name, method.name, failure);
            }
        }
        int changed = 0;
        for (var it = owner.methods.listIterator(); it.hasNext();) {
            var method = it.next();
            if (shouldSkip(method)) continue;
            try {
                var copy = new MethodNode(method.access, method.name, method.desc, method.signature,
                        method.exceptions.toArray(String[]::new));
                method.accept(copy);
                var increase = index.increase(owner.name, copy);
                if (increase.isPresent()) {
                    guardIncrease(copy, increase.get());
                } else if (fields.size() != 1 || !overlays.contains(copy.name) || !copy.desc.equals("(III)I")
                        || !guardOverlay(owner.name, copy, fields.iterator().next())) continue;
                new Analyzer<>(new BasicVerifier()).analyze(owner.name, copy);
                it.set(copy);
                LOGGER.info("Guarded external vitality {} in {}.{}", increase.isPresent() ? "increase" : "overlay", owner.name, method.name);
                changed++;
            } catch (AnalyzerException | RuntimeException | LinkageError failure) {
                LOGGER.warn("Could not verify vitality protection in {}.{}; preserving original method", owner.name, method.name, failure);
            }
        }
        return changed;
    }

    private static boolean shouldSkip(MethodNode method) {
        if ((method.access & (ACC_STATIC | ACC_SYNCHRONIZED | ACC_NATIVE | ACC_ABSTRACT)) != ACC_STATIC
                || !method.tryCatchBlocks.isEmpty() || method.instructions.size() > 2048
                || ((long) method.maxStack + method.maxLocals) * method.instructions.size() > 131072) return true;
        for (var node : method.instructions) {
            if (node instanceof MethodInsnNode call && (call.owner.equals(SCOPE) || call.owner.equals(CLIENT))) return true;
        }
        return false;
    }

    private static void guardIncrease(MethodNode method, ExternalVitalFlowIndex.Increase site) {
        int base = VectorHealthFieldTransformer.localCapacity(method);
        var capture = new InsnList();
        capture.add(new InsnNode(DUP2));
        capture.add(new VarInsnNode(ISTORE, base + (site.reversed() ? 0 : 1)));
        capture.add(new VarInsnNode(ISTORE, base + (site.reversed() ? 1 : 0)));
        method.instructions.insertBefore(site.sum(), capture);
        var guard = new InsnList();
        guard.add(new VarInsnNode(ISTORE, base + 2));
        guard.add(new VarInsnNode(ALOAD, 0));
        guard.add(new VarInsnNode(ILOAD, base));
        guard.add(new VarInsnNode(ILOAD, base + 1));
        guard.add(new VarInsnNode(ILOAD, base + 2));
        guard.add(new MethodInsnNode(INVOKESTATIC, SCOPE, "blockExternalIncrease",
                "(Lnet/minecraft/server/level/ServerPlayer;III)Z", false));
        var allow = new LabelNode();
        guard.add(new JumpInsnNode(IFEQ, allow));
        guard.add(new InsnNode(RETURN));
        guard.add(allow);
        guard.add(new VarInsnNode(ILOAD, base + 2));
        method.instructions.insert(site.value(), guard);
        method.maxStack = Math.max(method.maxStack + 2, 4);
        method.maxLocals = base + 3;
    }

    private static void collectRestrictions(String owner, MethodNode method, ExternalVitalHudIndex.Amount amount,
                                            Set<String> fields) throws AnalyzerException {
        String payload = Type.getArgumentTypes(method.desc)[1].getInternalName();
        var frames = new Analyzer<>(new SourceInterpreter(ASM9) {
            @Override public SourceValue copyOperation(AbstractInsnNode instruction, SourceValue value) { return value; }
            @Override public SourceValue unaryOperation(AbstractInsnNode instruction, SourceValue value) {
                return instruction.getOpcode() == D2I ? new SourceValue(1, value.insns) : super.unaryOperation(instruction, value);
            }
        }).analyze(owner, method);
        var amounts = new HashSet<String>();
        var limits = new HashSet<String>();
        for (var node : method.instructions) {
            if (!(node instanceof FieldInsnNode field) || !field.owner.equals(owner) || !field.desc.equals("I")) continue;
            if (node.getOpcode() == PUTSTATIC) {
                var frame = frames[method.instructions.indexOf(node)];
                if (frame == null) continue;
                var sources = frame.getStack(frame.getStackSize() - 1).insns;
                if (sources.size() == 1 && sources.iterator().next() instanceof FieldInsnNode component
                        && component.getOpcode() == GETFIELD && component.owner.equals("net/minecraft/world/phys/Vec3")
                        && component.name.equals(amount.axis()) && component.desc.equals("D")
                        && previous(component) instanceof MethodInsnNode getter && getter.owner.equals(payload) && getter.name.equals(amount.getter())
                        && getter.desc.equals("()Lnet/minecraft/world/phys/Vec3;")
                        && previous(getter) instanceof VarInsnNode load && load.getOpcode() == ALOAD && load.var == 1) {
                    amounts.add(field.name);
                }
            } else if (node.getOpcode() == GETSTATIC && next(node).getOpcode() == ISUB) {
                var max = previous(node);
                if (max.getOpcode() == D2I && previous(max) instanceof MethodInsnNode floor
                        && floor.owner.equals("java/lang/Math") && floor.name.equals("floor")
                        && previous(floor).getOpcode() == F2D) max = previous(previous(floor));
                if (max instanceof MethodInsnNode getter && getter.name.equals("getMaxHealth") && getter.desc.equals("()F")
                        && getter.owner.equals("net/minecraft/client/player/LocalPlayer")) limits.add(field.name);
            }
        }
        amounts.retainAll(limits);
        fields.addAll(amounts);
    }

    private static boolean guardOverlay(String owner, MethodNode method, String name) {
        boolean limit = false;
        boolean positive = false;
        for (var node : method.instructions.toArray()) {
            if (node instanceof FieldInsnNode field && node.getOpcode() == GETSTATIC && field.owner.equals(owner)
                    && field.name.equals(name) && field.desc.equals("I")) {
                if (next(node).getOpcode() == ISUB && previous(node).getOpcode() == ILOAD) limit = true;
                else if (next(node).getOpcode() == IFLE) positive = true;
                else return false;
                method.instructions.insert(node, new MethodInsnNode(INVOKESTATIC, CLIENT,
                        "visibleExternalRestriction", "(I)I", false));
            } else if (node instanceof FieldInsnNode || node instanceof MethodInsnNode || node instanceof InvokeDynamicInsnNode
                    || node.getOpcode() >= IASTORE && node.getOpcode() <= SASTORE) return false;
        }
        return limit && positive;
    }

    private static AbstractInsnNode previous(AbstractInsnNode node) {
        do node = node.getPrevious(); while (node != null && node.getOpcode() < 0);
        return node == null ? new InsnNode(NOP) : node;
    }

    private static AbstractInsnNode next(AbstractInsnNode node) {
        do node = node.getNext(); while (node != null && node.getOpcode() < 0);
        return node == null ? new InsnNode(NOP) : node;
    }
}
