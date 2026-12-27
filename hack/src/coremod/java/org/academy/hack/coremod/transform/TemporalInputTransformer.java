package org.academy.hack.coremod.transform;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

import java.util.ArrayList;
import java.util.Set;
import java.util.function.Predicate;

final class TemporalInputTransformer {
    static final String RUNTIME = "org/academy/internal/client/time/TemporalClientRuntime";
    static final String ATTACK_INPUT = "org/academy/internal/client/ability/AbilityAttackInput";
    private static final String SCOPE = RUNTIME + "$InputBoundaryScope";
    private static final String INPUT = "net/minecraft/client/player/Input";
    private static final String CAMERA = "net/minecraft/client/Camera";
    static final Set<String> INPUT_KEYS = Set.of("up", "down", "left", "right", "jumping", "shiftKeyDown");
    static final Set<String> INPUT_MOVEMENT = Set.of("leftImpulse", "forwardImpulse");
    private static final Set<String> INPUT_OWNERS = Set.of(INPUT, "net/minecraft/client/player/KeyboardInput");

    private TemporalInputTransformer() {}

    static boolean cameraField(String owner, String name) {
        if (!owner.equals(CAMERA)) return false;
        return switch (name) {
            case "position", "entity", "xRot", "yRot", "rotation", "eyeHeight", "eyeHeightOld",
                    "blockPosition", "forwards", "up", "left", "roll", "partialTickTime" -> true;
            default -> false;
        };
    }

    static boolean candidate(String name) {
        return !name.startsWith("java/") && !name.startsWith("javax/") && !name.startsWith("jdk/")
                && !name.startsWith("sun/") && !name.startsWith("org/objectweb/")
                && !name.startsWith("org/spongepowered/") && !name.startsWith("net/neoforged/fml/")
                && !name.startsWith("org/lwjgl/") && !name.startsWith("kotlin/")
                && !name.startsWith("com/google/") && !name.startsWith("org/jetbrains/")
                && !name.startsWith("org/slf4j/") && !name.startsWith("org/apache/");
    }

    static int apply(ClassNode owner) {
        return apply(owner, field -> INPUT_OWNERS.contains(field.owner));
    }

    static int apply(ClassNode owner, Predicate<FieldInsnNode> inheritedInputField) {
        if (RUNTIME.equals(owner.name)) return RuntimeHookActivation.install(owner, "markInputHookActive");
        int count = 0;
        for (var method : owner.methods) {
            if (owner.name.equals("net/minecraft/client/Minecraft") && method.name.equals("handleKeybinds")
                    && method.desc.equals("()V")) count += attackInput(method, "handleKeybinds",
                    "(Lnet/minecraft/client/Minecraft;)V");
            if (owner.name.equals("net/minecraft/client/KeyMapping") && method.name.equals("click")
                    && method.desc.equals("(Lcom/mojang/blaze3d/platform/InputConstants$Key;)V"))
                count += attackInput(method, "keyClicked", method.desc);
            if (owner.name.equals("net/minecraft/client/KeyboardHandler") && method.name.equals("keyPress")
                    && method.desc.equals("(JIIII)V"))
                count += scope(method, "beginKeyboardInput");
            if (owner.name.equals("net/minecraft/client/MouseHandler") && method.name.equals("onPress")
                    && method.desc.equals("(JIII)V"))
                count += scope(method, "beginMouseInput");
            if (owner.name.equals(CAMERA) && Set.of("setPosition", "setRotation", "move").contains(method.name)
                    && Type.getReturnType(method.desc).equals(Type.VOID_TYPE) && (method.access & Opcodes.ACC_STATIC) == 0)
                count += cameraGuard(method);
            for (var instruction : method.instructions.toArray()) {
                if (!(instruction instanceof FieldInsnNode field) || field.getOpcode() != Opcodes.PUTFIELD) continue;
                if (cameraField(field.owner, field.name) && Type.getType(field.desc).getSize() == 1
                        && (!owner.name.equals(CAMERA) || MixinInjectorMetadata.mergedSource(method).isPresent())) {
                    count += guardCameraField(method, field, owner.name.equals(CAMERA));
                    continue;
                }
                if (inputField(field.name, field.desc) && inheritedInputField.test(field)) {
                    if (guardedWrite(field, "guardInputWrite")) continue;
                    method.instructions.insertBefore(field, guardInputField(field, RUNTIME, "guardInputWrite"));
                    count++;
                    continue;
                }
                if (!field.owner.equals(CAMERA) || !field.name.equals("detached") || !field.desc.equals("Z")
                        || guardedWrite(field, "guardCameraDetached")) continue;
                var code = new InsnList();
                code.add(new InsnNode(Opcodes.DUP2));
                code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME, "guardCameraDetached", "(L" + CAMERA + ";Z)Z", false));
                code.add(new InsnNode(Opcodes.SWAP));
                code.add(new InsnNode(Opcodes.POP));
                method.instructions.insertBefore(field, code);
                count++;
            }
        }
        return count;
    }

    static boolean inputField(String name, String descriptor) {
        return descriptor.equals("Z") && INPUT_KEYS.contains(name) || descriptor.equals("F") && INPUT_MOVEMENT.contains(name);
    }

    static InsnList guardInputField(FieldInsnNode field, String owner, String helper) {
        var code = new InsnList();
        code.add(new InsnNode(Opcodes.SWAP));
        code.add(new InsnNode(Opcodes.DUP_X1));
        code.add(new InsnNode(Opcodes.DUP_X1));
        code.add(new FieldInsnNode(Opcodes.GETFIELD, field.owner, field.name, field.desc));
        code.add(new InsnNode(Opcodes.SWAP));
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, owner, helper,
                "(L" + INPUT + ";" + field.desc + field.desc + ")" + field.desc, false));
        return code;
    }

    private static int attackInput(MethodNode method, String helper, String descriptor) {
        for (var instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call && call.owner.equals(ATTACK_INPUT)
                    && call.name.equals(helper)) return 0;
        }
        var code = new InsnList();
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, ATTACK_INPUT, helper, descriptor, false));
        method.instructions.insert(code);
        return 1;
    }

    private static boolean guardedWrite(FieldInsnNode field, String helper) {
        var before = field.getPrevious();
        if (before != null && before.getOpcode() == Opcodes.POP && before.getPrevious() != null)
            before = before.getPrevious().getPrevious();
        return before instanceof MethodInsnNode call && call.owner.equals(RUNTIME) && call.name.equals(helper);
    }

    private static int guardCameraField(MethodNode method, FieldInsnNode field, boolean merged) {
        if (field.getPrevious() instanceof LabelNode label && label.getPrevious() instanceof JumpInsnNode jump
                && jump.getOpcode() == Opcodes.GOTO && jump.label == field.getNext()) return 0;
        var write = new LabelNode();
        var done = new LabelNode();
        var code = new InsnList();
        code.add(new InsnNode(Opcodes.DUP2));
        code.add(new InsnNode(Opcodes.POP));
        String guard = merged ? "shouldBlockCameraMutation" : "protectsCamera";
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME, guard, "(L" + CAMERA + ";)Z", false));
        code.add(new JumpInsnNode(Opcodes.IFEQ, write));
        code.add(new InsnNode(Opcodes.POP2));
        code.add(new JumpInsnNode(Opcodes.GOTO, done));
        code.add(write);
        method.instructions.insertBefore(field, code);
        method.instructions.insert(field, done);
        return 1;
    }

    private static int cameraGuard(MethodNode method) {
        if (calls(method, "shouldBlockCameraMutation")) return 0;
        var proceed = new LabelNode();
        var code = new InsnList();
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME, "shouldBlockCameraMutation", "(L" + CAMERA + ";)Z", false));
        code.add(new JumpInsnNode(Opcodes.IFEQ, proceed));
        code.add(new InsnNode(Opcodes.RETURN));
        code.add(proceed);
        method.instructions.insert(code);
        return 1;
    }

    private static boolean calls(MethodNode method, String name) {
        for (var instruction : method.instructions) if (instruction instanceof MethodInsnNode call
                && call.owner.equals(RUNTIME) && call.name.equals(name)) return true;
        return false;
    }

    private static int scope(MethodNode method, String helper) {
        if (calls(method, helper)) return 0;
        int scopeLocal = method.maxLocals++;
        int failureLocal = method.maxLocals++;
        var start = new LabelNode();
        var end = new LabelNode();
        var failed = new LabelNode();
        var proceed = new LabelNode();
        var entry = new InsnList();
        int local = (method.access & Opcodes.ACC_STATIC) == 0 ? 1 : 0;
        for (var argument : Type.getArgumentTypes(method.desc)) {
            entry.add(new VarInsnNode(argument.getOpcode(Opcodes.ILOAD), local));
            local += argument.getSize();
        }
        entry.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME, helper,
                method.desc.substring(0, method.desc.length() - 1) + "L" + SCOPE + ";", false));
        entry.add(new VarInsnNode(Opcodes.ASTORE, scopeLocal));
        entry.add(start);
        for (var instruction : method.instructions.toArray()) if (instruction.getOpcode() == Opcodes.RETURN)
            method.instructions.insertBefore(instruction, finishScope(scopeLocal, "close"));
        entry.add(new VarInsnNode(Opcodes.ALOAD, scopeLocal));
        entry.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, SCOPE, "consumed", "()Z", false));
        entry.add(new JumpInsnNode(Opcodes.IFEQ, proceed));
        entry.add(finishScope(scopeLocal, "close"));
        entry.add(new InsnNode(Opcodes.RETURN));
        entry.add(proceed);
        method.instructions.insert(entry);
        method.instructions.add(end);
        method.instructions.add(failed);
        method.instructions.add(new VarInsnNode(Opcodes.ASTORE, failureLocal));
        method.instructions.add(finishScope(scopeLocal, "abort"));
        method.instructions.add(new VarInsnNode(Opcodes.ALOAD, failureLocal));
        method.instructions.add(new InsnNode(Opcodes.ATHROW));
        if (method.tryCatchBlocks == null) method.tryCatchBlocks = new ArrayList<>();
        method.tryCatchBlocks.add(new TryCatchBlockNode(start, end, failed, null));
        return 1;
    }

    private static InsnList finishScope(int local, String method) {
        var result = new InsnList();
        result.add(new VarInsnNode(Opcodes.ALOAD, local));
        result.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, SCOPE, method, "()V", false));
        return result;
    }
}
