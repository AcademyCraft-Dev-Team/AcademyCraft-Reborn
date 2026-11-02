package org.academy.internal.coremod.transform;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Load-time guards on the merged Minecraft methods, including their final implementations.
 * This independently authored transformer uses neither Unsafe nor runtime class redefinition.
 * The authority remains ordinary JVM code: an agent that replaces these guards or directly
 * rewrites their private ledger is outside the protection supplied by the main mod.
 */
public final class MisakaProtectionTransformer {
    static final String SISTER = "org/academy/internal/common/world/entity/misaka/MisakaSisterEntity";
    static final String VITAL = "org/academy/internal/common/world/entity/misaka/protection/MisakaVitalState";
    static final String LIFECYCLE = "org/academy/internal/common/world/entity/misaka/protection/MisakaLifecycleGuard";
    private static final String ENTITY = "Lnet/minecraft/world/entity/Entity;";
    private static final String LIVING = "Lnet/minecraft/world/entity/LivingEntity;";
    private static final String REASON = "Lnet/minecraft/world/entity/Entity$RemovalReason;";

    private MisakaProtectionTransformer() {}

    public static void applyLiving(ClassNode owner) {
        protectHealth(method(owner, "getHealth", "()F"), "health", 1.0f);
        protectHealth(method(owner, "getMaxHealth", "()F"), "maximum", 20.0f);
        protectBoolean(method(owner, "isAlive", "()Z"), "isAlive");
        var dying = method(owner, "isDeadOrDying", "()Z");
        for (var instruction : dying.instructions.toArray()) {
            if (instruction.getOpcode() != Opcodes.IRETURN) continue;
            var guard = new InsnList();
            var ordinary = new LabelNode();
            guard.add(new VarInsnNode(Opcodes.ALOAD, 0));
            guard.add(new TypeInsnNode(Opcodes.INSTANCEOF, SISTER));
            guard.add(new JumpInsnNode(Opcodes.IFEQ, ordinary));
            guard.add(new InsnNode(Opcodes.POP));
            guard.add(new InsnNode(Opcodes.ICONST_0));
            guard.add(ordinary);
            dying.instructions.insertBefore(instruction, guard);
        }
        changed(dying, 2);
        protectRemoval(method(owner, "remove", "(" + REASON + ")V"));
        protectDeathEntry(method(owner, "kill", "(Lnet/minecraft/server/level/ServerLevel;)V"));
        protectDeathEntry(method(owner, "die", "(Lnet/minecraft/world/damagesource/DamageSource;)V"));
    }

    public static void applyEntity(ClassNode owner) {
        protectRemoval(method(owner, "remove", "(" + REASON + ")V"));
        protectRemoval(method(owner, "setRemoved", "(" + REASON + ")V"));
        protectDimensionExit(method(owner, "removeAfterChangingDimensions", "()V"));
        protectDeathEntry(method(owner, "kill", "(Lnet/minecraft/server/level/ServerLevel;)V"));
        protectSaveReason(method(owner, "shouldBeSaved", "()Z"));
        protectSaveReason(method(owner, "saveAsPassenger", "(Lnet/minecraft/world/level/storage/ValueOutput;)Z"));
        protectBoolean(method(owner, "isRemoved", "()Z"), "isRemoved");
        protectBoolean(method(owner, "isAlive", "()Z"), "isAlive");
        var reason = method(owner, "getRemovalReason", "()" + REASON);
        int result = reason.maxLocals++;
        for (var instruction : reason.instructions.toArray()) {
            if (instruction.getOpcode() != Opcodes.ARETURN) continue;
            var guard = new InsnList();
            guard.add(new VarInsnNode(Opcodes.ASTORE, result));
            guard.add(new VarInsnNode(Opcodes.ALOAD, 0));
            guard.add(new VarInsnNode(Opcodes.ALOAD, result));
            guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, LIFECYCLE, "removalReason",
                    "(" + ENTITY + REASON + ")" + REASON, false));
            reason.instructions.insertBefore(instruction, guard);
        }
        changed(reason, 2);
    }

    public static void applyMob(ClassNode owner) {
        protectDimensionExit(method(owner, "removeAfterChangingDimensions", "()V"));
    }

    static void protectDimensionExit(MethodNode method) {
        var guard = new InsnList();
        var allowed = new LabelNode();
        guard.add(new VarInsnNode(Opcodes.ALOAD, 0));
        guard.add(new FieldInsnNode(Opcodes.GETSTATIC, "net/minecraft/world/entity/Entity$RemovalReason",
                "CHANGED_DIMENSION", REASON));
        guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, LIFECYCLE, "allowRemoval",
                "(" + ENTITY + REASON + ")Z", false));
        guard.add(new JumpInsnNode(Opcodes.IFNE, allowed));
        guard.add(new InsnNode(Opcodes.RETURN));
        guard.add(allowed);
        method.instructions.insert(guard);
        changed(method, 2);
    }

    private static void protectSaveReason(MethodNode method) {
        // Preserve vanilla passenger rules while preventing a forged raw reason from suppressing persistence.
        for (var instruction : method.instructions.toArray()) {
            if (!(instruction instanceof FieldInsnNode field) || field.getOpcode() != Opcodes.GETFIELD
                    || !field.owner.equals("net/minecraft/world/entity/Entity") || !field.name.equals("removalReason")) continue;
            method.instructions.insertBefore(field, new InsnNode(Opcodes.DUP));
            method.instructions.insert(field, new MethodInsnNode(Opcodes.INVOKESTATIC, LIFECYCLE, "removalReason",
                    "(" + ENTITY + REASON + ")" + REASON, false));
        }
        changed(method, method.maxStack + 1);
    }

    static void protectHealth(MethodNode method, String reader, float minimum) {
        int result = method.maxLocals++;
        int returns = 0;
        for (var instruction : method.instructions.toArray()) {
            if (instruction.getOpcode() != Opcodes.FRETURN) continue;
            var guard = new InsnList();
            var ordinary = new LabelNode();
            var finite = new LabelNode();
            var done = new LabelNode();
            guard.add(new VarInsnNode(Opcodes.FSTORE, result));
            guard.add(new VarInsnNode(Opcodes.ALOAD, 0));
            guard.add(new TypeInsnNode(Opcodes.INSTANCEOF, SISTER));
            guard.add(new JumpInsnNode(Opcodes.IFEQ, ordinary));
            guard.add(new VarInsnNode(Opcodes.ALOAD, 0));
            guard.add(new VarInsnNode(Opcodes.FLOAD, result));
            guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, VITAL, reader,
                    "(" + LIVING + "F)F", false));
            guard.add(new VarInsnNode(Opcodes.FSTORE, result));
            // Keep the invariant physically in the parent method even if a provider returns corrupt data.
            guard.add(new VarInsnNode(Opcodes.FLOAD, result));
            guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "java/lang/Float", "isFinite", "(F)Z", false));
            guard.add(new JumpInsnNode(Opcodes.IFNE, finite));
            guard.add(new LdcInsnNode(minimum));
            guard.add(new JumpInsnNode(Opcodes.GOTO, done));
            guard.add(finite);
            guard.add(new LdcInsnNode(minimum));
            guard.add(new VarInsnNode(Opcodes.FLOAD, result));
            guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "java/lang/Math", "max", "(FF)F", false));
            guard.add(new JumpInsnNode(Opcodes.GOTO, done));
            guard.add(ordinary);
            guard.add(new VarInsnNode(Opcodes.FLOAD, result));
            guard.add(done);
            method.instructions.insertBefore(instruction, guard);
            returns++;
        }
        if (returns == 0) throw new IllegalStateException("Missing float return in " + method.name);
        // A corrupt DataItem may no longer even hold a Float. Read the accepted state before
        // vanilla's CHECKCAST/attribute dereference, so corruption cannot throw before our return guard.
        var entry = new InsnList();
        var vanilla = new LabelNode();
        var finite = new LabelNode();
        entry.add(new VarInsnNode(Opcodes.ALOAD, 0));
        entry.add(new TypeInsnNode(Opcodes.INSTANCEOF, SISTER));
        entry.add(new JumpInsnNode(Opcodes.IFEQ, vanilla));
        entry.add(new VarInsnNode(Opcodes.ALOAD, 0));
        entry.add(new LdcInsnNode(minimum));
        entry.add(new MethodInsnNode(Opcodes.INVOKESTATIC, VITAL, reader, "(" + LIVING + "F)F", false));
        entry.add(new VarInsnNode(Opcodes.FSTORE, result));
        entry.add(new VarInsnNode(Opcodes.FLOAD, result));
        entry.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "java/lang/Float", "isFinite", "(F)Z", false));
        entry.add(new JumpInsnNode(Opcodes.IFNE, finite));
        entry.add(new LdcInsnNode(minimum));
        entry.add(new InsnNode(Opcodes.FRETURN));
        entry.add(finite);
        entry.add(new LdcInsnNode(minimum));
        entry.add(new VarInsnNode(Opcodes.FLOAD, result));
        entry.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "java/lang/Math", "max", "(FF)F", false));
        entry.add(new InsnNode(Opcodes.FRETURN));
        entry.add(vanilla);
        method.instructions.insert(entry);
        changed(method, 2);
    }

    private static void protectBoolean(MethodNode method, String reader) {
        int result = method.maxLocals++;
        for (var instruction : method.instructions.toArray()) {
            if (instruction.getOpcode() != Opcodes.IRETURN) continue;
            var guard = new InsnList();
            guard.add(new VarInsnNode(Opcodes.ISTORE, result));
            guard.add(new VarInsnNode(Opcodes.ALOAD, 0));
            guard.add(new VarInsnNode(Opcodes.ILOAD, result));
            guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, LIFECYCLE, reader,
                    "(" + ENTITY + "Z)Z", false));
            method.instructions.insertBefore(instruction, guard);
        }
        changed(method, 2);
    }

    private static void protectRemoval(MethodNode method) {
        var guard = new InsnList();
        var allowed = new LabelNode();
        guard.add(new VarInsnNode(Opcodes.ALOAD, 0));
        guard.add(new VarInsnNode(Opcodes.ALOAD, 1));
        guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, LIFECYCLE, "allowRemoval",
                "(" + ENTITY + REASON + ")Z", false));
        guard.add(new JumpInsnNode(Opcodes.IFNE, allowed));
        guard.add(new InsnNode(Opcodes.RETURN));
        guard.add(allowed);
        method.instructions.insert(guard);
        changed(method, 2);
    }

    private static void protectDeathEntry(MethodNode method) {
        var guard = new InsnList();
        var ordinary = new LabelNode();
        guard.add(new VarInsnNode(Opcodes.ALOAD, 0));
        guard.add(new TypeInsnNode(Opcodes.INSTANCEOF, SISTER));
        guard.add(new JumpInsnNode(Opcodes.IFEQ, ordinary));
        guard.add(new InsnNode(Opcodes.RETURN));
        guard.add(ordinary);
        method.instructions.insert(guard);
        changed(method, 1);
    }

    private static MethodNode method(ClassNode owner, String name, String descriptor) {
        return owner.methods.stream().filter(method -> method.name.equals(name) && method.desc.equals(descriptor))
                .findFirst().orElseThrow(() -> new IllegalStateException(
                        "Missing protected method " + owner.name + "." + name + descriptor));
    }

    private static void changed(MethodNode method, int stack) {
        method.maxStack = Math.max(method.maxStack, stack);
        // NeoForge computes frames after simple class processors; stale merged frames must not survive new branches.
        for (var instruction : method.instructions.toArray()) {
            if (instruction instanceof FrameNode) method.instructions.remove(instruction);
        }
    }
}
