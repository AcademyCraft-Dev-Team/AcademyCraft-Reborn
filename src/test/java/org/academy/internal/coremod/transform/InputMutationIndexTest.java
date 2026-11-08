package org.academy.internal.coremod.transform;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.*;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class InputMutationIndexTest {
    @Test void selectsActualWritesButNotSameNamedReadsOrUnrelatedFields() {
        var selected = new HashSet<String>();
        InputMutationIndex.inspect(fixture(null, Opcodes.PUTFIELD,
                "Lnet/minecraft/world/entity/player/Input;"), selected);
        assertEquals(Set.of("fixture/Writer"), selected);
        selected.clear();
        InputMutationIndex.inspect(fixture(null, Opcodes.GETFIELD,
                "Lnet/minecraft/world/entity/player/Input;"), selected);
        InputMutationIndex.inspect(fixture(null, Opcodes.PUTFIELD, "Ljava/lang/Object;"), selected);
        assertTrue(selected.isEmpty());
    }

    @Test void indexesWovenTargetInsteadOfTryingToLoadMixinClasses() {
        var selected = new HashSet<String>();
        InputMutationIndex.inspect(fixture("fixture.Target", Opcodes.PUTFIELD,
                "Lnet/minecraft/world/entity/player/Input;"), selected);
        assertEquals(Set.of("fixture/Target"), selected);
    }

    @Test void handlesClassLiteralMixinTargets() {
        var selected = new HashSet<String>();
        InputMutationIndex.inspect(fixture(Type.getObjectType("fixture/LiteralTarget"), Opcodes.PUTFIELD,
                "Lnet/minecraft/world/entity/player/Input;"), selected);
        assertEquals(Set.of("fixture/LiteralTarget"), selected);
    }

    @Test void indexesImplicitAccessorSetterOnCustomInputMixin() {
        var writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT,
                "fixture/Accessor", null, "java/lang/Object", null);
        var mixin = writer.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        var array = mixin.visitArray("targets");
        array.visit(null, "fixture.CustomInput");
        array.visitEnd();
        mixin.visitEnd();
        var setter = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "setMoveVector",
                "(Lnet/minecraft/world/phys/Vec2;)V", null, null);
        setter.visitAnnotation("Lorg/spongepowered/asm/mixin/gen/Accessor;", true).visitEnd();
        setter.visitEnd();
        writer.visitEnd();
        var selected = new HashSet<String>();
        InputMutationIndex.inspect(writer.toByteArray(), selected);
        assertEquals(Set.of("fixture/CustomInput"), selected);
    }

    private static byte[] fixture(Object target, int opcode, String descriptor) {
        var writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "fixture/Writer", null, "java/lang/Object", null);
        if (target != null) {
            var mixin = writer.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
            var targets = mixin.visitArray(target instanceof Type ? "value" : "targets");
            targets.visit(null, target);
            targets.visitEnd();
            mixin.visitEnd();
        }
        var method = writer.visitMethod(Opcodes.ACC_PUBLIC, "write", "()V", null, null);
        method.visitCode();
        method.visitVarInsn(Opcodes.ALOAD, 0);
        if (opcode == Opcodes.PUTFIELD) method.visitInsn(Opcodes.ACONST_NULL);
        method.visitFieldInsn(opcode, "fixture/CustomInput", "keyPresses", descriptor);
        if (opcode == Opcodes.GETFIELD) method.visitInsn(Opcodes.POP);
        method.visitInsn(Opcodes.RETURN);
        method.visitMaxs(2, 1);
        method.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }
}
