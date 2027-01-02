package org.academy.hack.coremod.transform;

import net.neoforged.fml.jarcontents.JarResource;
import net.neoforged.fml.jarcontents.JarResourceAttributes;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class InputMutationIndexTest {
    private static void inspect(byte[] bytes, Set<String> targets) {
        InputMutationIndex.inspect(bytes, new String(bytes, StandardCharsets.ISO_8859_1), targets);
    }

    private static byte[] fixture(@Nullable Object target, int opcode, String descriptor) {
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

    @Test
    void sharesOneClassReadWithTheAttachmentIndexAndKeepsInputPathFiltering() {
        var writer = new CountingResource(fixture(null, Opcodes.PUTFIELD,
                "Lnet/minecraft/world/entity/player/Input;"));
        var excluded = new CountingResource(fixture("fixture.ExcludedTarget", Opcodes.PUTFIELD,
                "Lnet/minecraft/world/entity/player/Input;"));
        var text = new CountingResource(new byte[0]);

        var indexes = StartupClassIndexes.scan(visitor -> {
            visitor.visit("fixture/Writer.class", writer);
            visitor.visit("kotlin/Excluded.class", excluded);
            visitor.visit("readme.txt", text);
        });

        assertEquals(1, writer.opens);
        assertEquals(1, excluded.opens);
        assertEquals(0, text.opens);
        assertTrue(indexes.attachments().targets().isEmpty());
        assertTrue(indexes.inputMutations().contains("fixture/Writer"));
        assertTrue(indexes.inputMutations().contains("net/minecraft/client/KeyboardHandler"));
        assertFalse(indexes.inputMutations().contains("fixture/ExcludedTarget"));
    }

    @Test
    void selectsActualWritesButNotSameNamedReadsOrUnrelatedFields() {
        var selected = new HashSet<String>();
        inspect(fixture(null, Opcodes.PUTFIELD,
                "Lnet/minecraft/world/entity/player/Input;"), selected);
        assertEquals(Set.of("fixture/Writer"), selected);
        selected.clear();
        inspect(fixture(null, Opcodes.GETFIELD,
                "Lnet/minecraft/world/entity/player/Input;"), selected);
        inspect(fixture(null, Opcodes.PUTFIELD, "Ljava/lang/Object;"), selected);
        assertTrue(selected.isEmpty());
    }

    @Test
    void indexesWovenTargetInsteadOfTryingToLoadMixinClasses() {
        var selected = new HashSet<String>();
        inspect(fixture("fixture.Target", Opcodes.PUTFIELD,
                "Lnet/minecraft/world/entity/player/Input;"), selected);
        assertEquals(Set.of("fixture/Target"), selected);
    }

    @Test
    void handlesClassLiteralMixinTargets() {
        var selected = new HashSet<String>();
        inspect(fixture(Type.getObjectType("fixture/LiteralTarget"), Opcodes.PUTFIELD,
                "Lnet/minecraft/world/entity/player/Input;"), selected);
        assertEquals(Set.of("fixture/LiteralTarget"), selected);
    }

    @Test
    void indexesImplicitAccessorSetterOnCustomInputMixin() {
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
        inspect(writer.toByteArray(), selected);
        assertEquals(Set.of("fixture/CustomInput"), selected);
    }

    private static final class CountingResource implements JarResource {
        private final byte[] bytes;
        private int opens;

        private CountingResource(byte[] bytes) {
            this.bytes = bytes;
        }

        @Override
        public InputStream open() {
            opens++;
            return new ByteArrayInputStream(bytes);
        }

        @Override
        public JarResourceAttributes attributes() {
            throw new UnsupportedOperationException();
        }

        @Override
        public JarResource retain() {
            return this;
        }
    }
}
