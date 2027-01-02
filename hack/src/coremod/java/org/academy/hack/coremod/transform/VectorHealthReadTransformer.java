package org.academy.hack.coremod.transform;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

public final class VectorHealthReadTransformer {
    public static final String LEDGER =
            "org/academy/internal/common/ability/accelerator/reflection/VectorHealthLedger";

    private VectorHealthReadTransformer() {
    }

    public static void apply(ClassNode owner) {
        if (LEDGER.equals(owner.name)) {
            RuntimeHookActivation.install(owner, "markReadGuardActive");
            return;
        }
        var method = owner.methods.stream()
                .filter(candidate -> candidate.name.equals("getHealth") && candidate.desc.equals("()F"))
                .findFirst().orElseThrow(() -> new IllegalStateException("LivingEntity.getHealth is missing"));
        var replaced = 0;
        for (var instruction : method.instructions.toArray()) {
            if (instruction.getOpcode() != Opcodes.FRETURN) continue;
            var guard = new InsnList();
            var resultSlot = method.maxLocals++;
            guard.add(new VarInsnNode(Opcodes.FSTORE, resultSlot));
            guard.add(new VarInsnNode(Opcodes.ALOAD, 0));
            guard.add(new VarInsnNode(Opcodes.FLOAD, resultSlot));
            guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, LEDGER, "guardFinalHealthRead",
                    "(Lnet/minecraft/world/entity/LivingEntity;F)F", false));
            method.instructions.insertBefore(instruction, guard);
            method.maxStack = Math.max(method.maxStack, 2);
            replaced++;
        }
        if (replaced == 0) throw new IllegalStateException("LivingEntity.getHealth has no float return");
    }

    /**
     * Guards overridden {@code getHealth()F} methods on third-party {@code LivingEntity} subclasses
     * that do not delegate to {@code super.getHealth()}, ensuring BossBars and AI see suppressed health.
     */
    public static int applyOverride(ClassNode owner) {
        var methodOpt = owner.methods.stream()
                .filter(candidate -> candidate.name.equals("getHealth") && candidate.desc.equals("()F")
                        && (candidate.access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) == 0)
                .findFirst();
        if (methodOpt.isEmpty()) return 0;
        var healthMethod = methodOpt.get();
        Set<String> backingFields = collectBackingFields(healthMethod);
        int replaced = guardMethodReturns(healthMethod);
        if (!backingFields.isEmpty()) {
            for (var candidate : owner.methods) {
                if (candidate == healthMethod || !candidate.desc.equals("()F")) continue;
                if ((candidate.access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) continue;
                String lower = candidate.name.toLowerCase(Locale.ROOT);
                if (lower.contains("maxhealth") || lower.contains("absorption")) continue;
                if (!sharesBackingFieldWithoutMutation(candidate, backingFields)) continue;
                replaced += guardMethodReturns(candidate);
            }
        }
        return replaced;
    }

    private static int guardMethodReturns(MethodNode method) {
        for (var insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && LEDGER.equals(call.owner)
                    && "guardFinalHealthRead".equals(call.name)) {
                return 0;
            }
        }
        int replaced = 0;
        int resultSlot = VectorHealthFieldTransformer.localCapacity(method);
        for (var instruction : method.instructions.toArray()) {
            if (instruction.getOpcode() != Opcodes.FRETURN) continue;
            var guard = new InsnList();
            guard.add(new VarInsnNode(Opcodes.FSTORE, resultSlot));
            guard.add(new VarInsnNode(Opcodes.ALOAD, 0));
            guard.add(new VarInsnNode(Opcodes.FLOAD, resultSlot));
            guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, LEDGER, "guardFinalHealthRead",
                    "(Lnet/minecraft/world/entity/LivingEntity;F)F", false));
            method.instructions.insertBefore(instruction, guard);
            method.maxStack = Math.max(method.maxStack, 2);
            method.maxLocals = Math.max(method.maxLocals, resultSlot + 1);
            replaced++;
        }
        return replaced;
    }

    private static Set<String> collectBackingFields(MethodNode method) {
        Set<String> fields = new HashSet<>();
        for (var insn : method.instructions) {
            if (insn instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETFIELD
                    && !field.owner.startsWith("java/") && !field.owner.startsWith("net/minecraft/")) {
                fields.add(field.owner + "#" + field.name + ":" + field.desc);
            }
        }
        return fields;
    }

    private static boolean sharesBackingFieldWithoutMutation(MethodNode method, Set<String> backingFields) {
        boolean shared = false;
        for (var insn : method.instructions) {
            int opcode = insn.getOpcode();
            if (opcode == Opcodes.PUTFIELD || opcode == Opcodes.PUTSTATIC) return false;
            if (insn instanceof FieldInsnNode field && opcode == Opcodes.GETFIELD) {
                if (backingFields.contains(field.owner + "#" + field.name + ":" + field.desc)) {
                    shared = true;
                }
            }
        }
        return shared;
    }
}
