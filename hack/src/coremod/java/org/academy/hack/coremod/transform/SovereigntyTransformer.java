package org.academy.hack.coremod.transform;

import org.jspecify.annotations.Nullable;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.slf4j.LoggerFactory;

import java.util.HashSet;

final class SovereigntyTransformer {
    static final String GATE = "org/academy/internal/common/entitycontrol/SovereigntyGate";
    static final String MOTION = "org/academy/internal/common/entitycontrol/EntityMotionGuard";
    static final String INPUT = "org/academy/internal/client/ability/InputSovereignty";
    private static final String CALLBACK = "org/spongepowered/asm/mixin/injection/callback/CallbackInfo";
    private static final String CLIENT_INPUT = "net/minecraft/client/player/ClientInput";
    private static final String KEY = "net/minecraft/client/KeyMapping";
    private static final String ENTITY = "net/minecraft/world/entity/Entity";
    private static final String LIVING = "net/minecraft/world/entity/LivingEntity";
    private static final org.slf4j.Logger LOGGER = LoggerFactory.getLogger(SovereigntyTransformer.class);

    private SovereigntyTransformer() {}

    static int apply(ClassNode owner, SovereigntySettings settings, InputFieldOwnership fields) {
        if (owner.name.startsWith("org/academy/")) return 0;
        var missing = new HashSet<String>();
        for (var site : settings.methods()) if (site.startsWith(owner.name + ".")) missing.add(site);
        int changes = 0;
        for (var method : owner.methods) {
            var site = owner.name + "." + method.name + method.desc;
            try {
                if (missing.remove(site) && (method.access & Opcodes.ACC_STATIC) == 0)
                    changes += guardCancellation(owner, method, settings, site);
                var source = MixinInjectorMetadata.mergedSource(method).orElse(owner.name);
                if (settings.trusts(source) || method.name.equals("<init>")) continue;
                for (var node : method.instructions.toArray()) {
                    if (node instanceof FieldInsnNode field && field.getOpcode() == Opcodes.PUTFIELD)
                        changes += guardField(owner, method, field, fields);
                    if (node instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKEVIRTUAL)
                        changes += guardCall(owner, method, call, fields);
                }
            } catch (RuntimeException | LinkageError unsupported) {
                LOGGER.warn("Skipping unsupported control site {}", site, unsupported);
            }
        }
        for (var site : missing) LOGGER.warn("Missing control method {}", site);
        return changes;
    }

    private static int guardCancellation(ClassNode owner, MethodNode method, SovereigntySettings settings, String site) {
        int count = 0;
        for (var node : method.instructions.toArray()) {
            if (!(node instanceof MethodInsnNode call) || !call.owner.equals(owner.name)
                    || !call.desc.contains("L" + CALLBACK) || !call.desc.endsWith(")V")) continue;
            var source = owner.methods.stream().filter(m -> m.name.equals(call.name) && m.desc.equals(call.desc))
                    .findFirst().flatMap(MixinInjectorMetadata::mergedSource);
            if (source.isEmpty() || settings.trusts(source.get())) continue;
            var load = next(call);
            if (!(load instanceof VarInsnNode var) || var.getOpcode() != Opcodes.ALOAD) continue;
            if (!(next(load) instanceof MethodInsnNode check) || !check.name.equals("isCancelled")
                    || !(check.owner.equals(CALLBACK) || check.owner.equals(CALLBACK + "Returnable"))
                    || !check.desc.equals("()Z") || check.getOpcode() != Opcodes.INVOKEVIRTUAL
                    || !(next(check) instanceof JumpInsnNode jump) || !shortCircuit(method, jump)) {
                LOGGER.debug("Skipping nonstandard cancellation at {}", site);
                continue;
            }
            var args = new InsnList();
            args.add(new LdcInsnNode(source.get()));
            args.add(new LdcInsnNode(site));
            args.add(new VarInsnNode(Opcodes.ALOAD, 0));
            method.instructions.insertBefore(check, args);
            method.instructions.set(check, new MethodInsnNode(Opcodes.INVOKESTATIC, GATE, "permitCancel",
                    "(L" + CALLBACK + ";Ljava/lang/String;Ljava/lang/String;Ljava/lang/Object;)Z", false));
            count++;
        }
        return count;
    }

    private static boolean shortCircuit(MethodNode method, JumpInsnNode branch) {
        if (branch.getOpcode() != Opcodes.IFEQ) return false;
        int expected = Type.getReturnType(method.desc).getOpcode(Opcodes.IRETURN);
        var cursor = branch.getNext();
        for (int i = 0; cursor != null && cursor != branch.label && i < 16; i++, cursor = cursor.getNext()) {
            if (cursor instanceof JumpInsnNode) return false;
            if (cursor.getOpcode() == expected) return true;
        }
        return false;
    }

    private static @Nullable AbstractInsnNode next(AbstractInsnNode node) {
        var cursor = node.getNext();
        while (cursor != null && cursor.getOpcode() < 0) cursor = cursor.getNext();
        return cursor;
    }

    private static int guardField(ClassNode owner, MethodNode method, FieldInsnNode field, InputFieldOwnership fields) {
        String target;
        switch (field.name + ":" + field.desc) {
            case "keyPresses:Lnet/minecraft/world/entity/player/Input;", "moveVector:Lnet/minecraft/world/phys/Vec2;" -> target = CLIENT_INPUT;
            case "clickCount:I", "isDown:Z" -> target = KEY;
            case "hurtTime:I" -> target = LIVING;
            default -> { return 0; }
        }
        if (!fields.inherits(owner, field.owner, target, field.name, field.desc)) return 0;
        var before = field.getPrevious();
        if (before != null && before.getOpcode() == Opcodes.POP && before.getPrevious() != null
                && before.getPrevious().getPrevious() instanceof MethodInsnNode hook
                && (hook.owner.equals(INPUT) || hook.owner.equals(MOTION))) return 0;
        var code = new InsnList();
        code.add(new InsnNode(Opcodes.DUP2));
        boolean hurt = target.equals(LIVING);
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, hurt ? MOTION : INPUT, hurt ? "filterHurt" : "filterWrite",
                "(L" + target + ";" + field.desc + ")" + field.desc, false));
        code.add(new InsnNode(Opcodes.SWAP));
        code.add(new InsnNode(Opcodes.POP));
        method.instructions.insertBefore(field, code);
        return 1;
    }

    private static int guardCall(ClassNode owner, MethodNode method, MethodInsnNode call, InputFieldOwnership fields) {
        boolean stop = call.name.equals("stopUsingItem") && call.desc.equals("()V");
        if (!stop && !(call.name.equals("setDeltaMovement") && (call.desc.equals("(DDD)V")
                || call.desc.equals("(Lnet/minecraft/world/phys/Vec3;)V")))) return 0;
        String target = stop ? LIVING : ENTITY;
        if (!fields.inherits(owner, call.owner, target, call.name, call.desc)) return 0;
        method.instructions.set(call, new MethodInsnNode(Opcodes.INVOKESTATIC, MOTION, stop ? "filterStop" : "filterVelocity",
                "(L" + target + ";" + call.desc.substring(1), false));
        return 1;
    }
}
