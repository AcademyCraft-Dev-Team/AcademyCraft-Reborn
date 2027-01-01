package org.academy.hack.coremod.transform;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class VectorMixinIntegrityTest {
    private static ClassNode sample() throws Exception {
        var node = new ClassNode();
        try (var stream = Sample.class.getResourceAsStream("VectorMixinIntegrityTest$Sample.class")) {
            assertNotNull(stream);
            new ClassReader(stream).accept(node, 0);
        }
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(method -> method.name.equals(name)).findFirst().orElseThrow();
    }

    private static void merged(MethodNode method, String source) {
        var annotation = new AnnotationNode("Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;");
        annotation.values = new ArrayList<>(List.of("mixin", source));
        if (method.visibleAnnotations == null) method.visibleAnnotations = new ArrayList<>();
        method.visibleAnnotations.add(annotation);
    }

    private static MethodNode helper(ClassNode owner, String name, int amount, String source) {
        var method = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, name, "()V", null, null);
        method.instructions.add(new FieldInsnNode(Opcodes.GETSTATIC, owner.name, "count", "I"));
        method.instructions.add(new LdcInsnNode(amount));
        method.instructions.add(new InsnNode(Opcodes.IADD));
        method.instructions.add(new FieldInsnNode(Opcodes.PUTSTATIC, owner.name, "count", "I"));
        method.instructions.add(new InsnNode(Opcodes.RETURN));
        merged(method, source);
        owner.methods.add(method);
        return method;
    }

    private static Class<?> define(ClassNode node) throws IllegalAccessException {
        var writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return MethodHandles.lookup().defineHiddenClass(writer.toByteArray(), true).lookupClass();
    }

    @Test
    void restoresInjectedAndOverwrittenMethodsWithoutRemovingAddedAbi() throws Throwable {
        var baseline = sample();
        var woven = sample();
        var compute = method(woven, "compute");
        var denied = helper(woven, "foreign", 1000, "external.Fixture");
        compute.instructions.insert(new MethodInsnNode(Opcodes.INVOKESTATIC, woven.name, denied.name, denied.desc, false));
        var overwritten = method(woven, "overwritten");
        method(baseline, "overwritten").exceptions = null;
        overwritten.exceptions = null;
        overwritten.instructions.clear();
        overwritten.instructions.add(new InsnNode(Opcodes.ICONST_0));
        overwritten.instructions.add(new InsnNode(Opcodes.IRETURN));
        merged(overwritten, "external.Fixture");
        woven.fields.add(new FieldNode(Opcodes.ACC_PUBLIC, "foreignField", "I", null, null));
        assertTrue(VectorMixinIntegrity.restore(baseline, woven, name -> false) >= 2);
        assertNotNull(method(woven, "foreign"));
        var type = define(woven);
        assertEquals(12, type.getMethod("compute", int.class).invoke(null, 7));
        assertEquals(19, type.getMethod("overwritten").invoke(null));
        assertEquals(0, type.getField("count").get(null));
        assertNotNull(type.getField("foreignField"));
    }

    @Test
    void sharedMethodKeepsAuthorizedCallbackWhileRevokingForeignCallback() throws Throwable {
        var baseline = sample();
        var woven = sample();
        var allowed = helper(woven, "allowed", 1, "owned.Fixture");
        var denied = helper(woven, "denied", 1000, "external.Fixture");
        var entry = new InsnList();
        entry.add(new MethodInsnNode(Opcodes.INVOKESTATIC, woven.name, allowed.name, allowed.desc, false));
        entry.add(new MethodInsnNode(Opcodes.INVOKESTATIC, woven.name, denied.name, denied.desc, false));
        method(woven, "compute").instructions.insert(entry);
        VectorMixinIntegrity.restore(baseline, woven, "owned.Fixture"::equals);
        var type = define(woven);
        assertEquals(12, type.getMethod("compute", int.class).invoke(null, 7));
        assertEquals(1, type.getField("count").get(null));
    }

    @Test
    void preservesReadAccessorButRevokesPrivateStateWriter() throws Throwable {
        var baseline = sample();
        var woven = sample();
        var read = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "read", "()I", null, null);
        read.instructions.add(new FieldInsnNode(Opcodes.GETSTATIC, woven.name, "count", "I"));
        read.instructions.add(new InsnNode(Opcodes.IRETURN));
        merged(read, "external.Accessor");
        woven.methods.add(read);
        var write = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "write", "(I)V", null, null);
        write.instructions.add(new VarInsnNode(Opcodes.ILOAD, 0));
        write.instructions.add(new FieldInsnNode(Opcodes.PUTSTATIC, woven.name, "count", "I"));
        write.instructions.add(new InsnNode(Opcodes.RETURN));
        write.maxLocals = 1;
        merged(write, "external.Accessor");
        woven.methods.add(write);
        VectorMixinIntegrity.restore(baseline, woven, name -> false);
        var type = define(woven);
        type.getMethod("write", int.class).invoke(null, 100);
        assertEquals(0, type.getMethod("read").invoke(null));
    }

    @Test
    void scopesOnlyOwnVectorAndSharedBoundaries() {
        assertTrue(VectorIntegrityPolicy.protects("org/academy/internal/common/ability/accelerator/reflection/VectorReflectionRuntime$Anchor"));
        assertTrue(VectorIntegrityPolicy.protects("org/academy/internal/server/time/TemporalRuntime$Lease"));
        assertFalse(VectorIntegrityPolicy.protects("net/minecraft/world/entity/LivingEntity"));
        assertFalse(VectorIntegrityPolicy.protects("optional/mod/Entity"));
    }

    @Test
    void mutableContainerAccessorDoesNotExposeProtectedStorage() throws Throwable {
        var baseline = sample();
        var woven = sample();
        woven.fields.add(new FieldNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "storage", "Ljava/util/Map;", null, null));
        var accessor = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "storage", "()Ljava/util/Map;", null, null);
        accessor.instructions.add(new FieldInsnNode(Opcodes.GETSTATIC, woven.name, "storage", "Ljava/util/Map;"));
        accessor.instructions.add(new InsnNode(Opcodes.ARETURN));
        merged(accessor, "external.MutableAccessor");
        woven.methods.add(accessor);
        VectorMixinIntegrity.restore(baseline, woven, name -> false);
        var type = define(woven);
        var storage = new HashMap<>(Map.of("owned", 1));
        type.getField("storage").set(null, storage);
        assertNull(type.getMethod("storage").invoke(null));
        assertEquals(1, storage.get("owned"));
    }

    @Test
    void unresolvedForeignInitializerCannotKeepExecutingSideEffects() throws Throwable {
        var baseline = sample();
        var woven = sample();
        var marker = "academy.test.foreign_initializer";
        var denied = new FieldNode(Opcodes.ACC_PUBLIC, "foreign", "Ljava/lang/String;", null, null);
        var authorized = new FieldNode(Opcodes.ACC_PUBLIC, "authorized", "I", null, null);
        denied.visibleAnnotations = new ArrayList<>();
        authorized.visibleAnnotations = new ArrayList<>();
        var source = new AnnotationNode("Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;");
        source.values = new ArrayList<>(List.of("mixin", "external.Fixture"));
        denied.visibleAnnotations.add(source);
        var trusted = new AnnotationNode(source.desc);
        trusted.values = new ArrayList<>(List.of("mixin", "owned.Fixture"));
        authorized.visibleAnnotations.add(trusted);
        woven.fields.add(denied);
        woven.fields.add(authorized);
        var code = new InsnList();
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new LdcInsnNode(marker));
        code.add(new LdcInsnNode("executed"));
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "java/lang/System", "setProperty",
                "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;", false));
        code.add(new FieldInsnNode(Opcodes.PUTFIELD, woven.name, denied.name, denied.desc));
        var constructor = method(woven, "<init>");
        for (var instruction : constructor.instructions)
            if (instruction.getOpcode() == Opcodes.RETURN) {
                constructor.instructions.insertBefore(instruction, code);
                break;
            }
        try {
            System.clearProperty(marker);
            VectorMixinIntegrity.restore(baseline, woven, "owned.Fixture"::equals);
            define(woven).getConstructor().newInstance();
            assertNull(System.getProperty(marker));
        } finally {
            System.clearProperty(marker);
        }
    }

    public static class Sample {
        public static int count;

        public static int compute(int value) {
            return value + 5;
        }

        public static int overwritten() {
            return 19;
        }
    }
}
