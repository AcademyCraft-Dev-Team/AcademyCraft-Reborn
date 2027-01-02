package org.academy.hack.coremod.transform;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

final class RuntimeHookActivation {
    private RuntimeHookActivation() {
    }

    static int install(ClassNode owner, String marker) {
        if (owner.methods.stream().noneMatch(method -> method.name.equals(marker) && method.desc.equals("()V")
                && (method.access & Opcodes.ACC_STATIC) != 0)) return 0;
        var initializer = owner.methods.stream().filter(method -> method.name.equals("<clinit>")).findFirst()
                .orElseGet(() -> {
                    var method = new MethodNode(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
                    method.instructions.add(new InsnNode(Opcodes.RETURN));
                    owner.methods.add(method);
                    return method;
                });
        for (var instruction : initializer.instructions) {
            if (instruction instanceof MethodInsnNode call && call.owner.equals(owner.name)
                    && call.name.equals(marker)) return 0;
        }
        for (var instruction : initializer.instructions.toArray()) {
            if (instruction.getOpcode() == Opcodes.RETURN) initializer.instructions.insertBefore(instruction,
                    new MethodInsnNode(Opcodes.INVOKESTATIC, owner.name, marker, "()V", false));
        }
        return 1;
    }
}
