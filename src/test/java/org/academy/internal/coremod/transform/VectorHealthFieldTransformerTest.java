package org.academy.internal.coremod.transform;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

import static org.junit.jupiter.api.Assertions.*;

class VectorHealthFieldTransformerTest {
    @Test
    void guardsAllNumericWidthsAndRemainsVerifiableAndIdempotent() throws Exception {
        var owner = new ClassNode();
        owner.version = Opcodes.V25;
        owner.access = Opcodes.ACC_PUBLIC;
        owner.name = "validation/GenericHealthStorage";
        owner.superName = "java/lang/Object";
        for (var descriptor : new String[]{"B", "S", "C", "F", "D", "I", "J"}) {
            var type = org.objectweb.asm.Type.getType(descriptor);
            owner.fields.add(new FieldNode(Opcodes.ACC_PUBLIC, "health" + descriptor + "Health", descriptor, null, null));
            var method = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "write" + descriptor,
                    "(L" + owner.name + ";" + descriptor + ")V", null, null);
            method.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
            method.instructions.add(new VarInsnNode(type.getOpcode(Opcodes.ILOAD), 1));
            method.instructions.add(new FieldInsnNode(Opcodes.PUTFIELD, owner.name, "health" + descriptor + "Health", descriptor));
            method.instructions.add(new InsnNode(Opcodes.RETURN));
            // Merged methods can reach this processor before ASM recalculates maxLocals.
            method.maxLocals = 0;
            owner.methods.add(method);
        }
        assertEquals(7, VectorHealthFieldTransformer.apply(owner, field -> true, field -> -1));
        for (var method : owner.methods) {
            for (var instruction : method.instructions.toArray()) {
                if (instruction.getOpcode() != Opcodes.PUTFIELD) continue;
                var label = new LabelNode();
                method.instructions.insertBefore(instruction, label);
                method.instructions.insertBefore(instruction, new LineNumberNode(20, label));
            }
        }
        assertEquals(0, VectorHealthFieldTransformer.apply(owner, field -> true, field -> -1));
        assertEquals(7, VectorHealthFieldTransformer.apply(owner, field -> true, field -> 1));
        assertEquals(0, VectorHealthFieldTransformer.apply(owner, field -> true, field -> 1));
        var writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        owner.accept(writer);
        var bytes = writer.toByteArray();
        var defined = new ClassLoader(getClass().getClassLoader()) {
            Class<?> loadFixture() { return defineClass(null, bytes, 0, bytes.length); }
        }.loadFixture();
        assertEquals(7, defined.getDeclaredMethods().length);
    }
}
