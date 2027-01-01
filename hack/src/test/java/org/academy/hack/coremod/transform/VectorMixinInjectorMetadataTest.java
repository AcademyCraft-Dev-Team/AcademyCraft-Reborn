package org.academy.hack.coremod.transform;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

class VectorMixinInjectorMetadataTest {
    private static void addRedirect(ClassNode baseline, ClassNode owner, String name, String descriptor, String target, int opcode) {
        var method = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, name, descriptor, null, null);
        var annotation = redirect(target, opcode);
        var operation = VectorMixinNeutralizer.redirectOperation(baseline, method, annotation);
        assertNotNull(operation, name);
        VectorMixinNeutralizer.neutralize(method, annotation, operation);
        owner.methods.add(method);
    }

    private static AnnotationNode redirect(String target, int opcode) {
        var at = new AnnotationNode("Lorg/spongepowered/asm/mixin/injection/At;");
        at.values = new ArrayList<>(List.of("target", target, "opcode", opcode));
        var redirect = new AnnotationNode(MixinInjectorMetadata.REDIRECT);
        redirect.values = new ArrayList<>(List.of("at", at));
        return redirect;
    }

    private static ClassNode sample() throws Exception {
        var owner = new ClassNode();
        try (var stream = Objects.requireNonNull(Sample.class.getResourceAsStream("VectorMixinInjectorMetadataTest$Sample.class"))) {
            new ClassReader(stream).accept(owner, 0);
        }
        owner.nestHostClass = null;
        return owner;
    }

    private static Class<?> define(ClassNode node) {
        var writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        byte[] bytes = writer.toByteArray();
        return new ClassLoader(VectorMixinInjectorMetadataTest.class.getClassLoader()) {
            Class<?> define() {
                return defineClass(node.name.replace('/', '.'), bytes, 0, bytes.length);
            }
        }.define();
    }

    @Test
    void removedConditionAnnotationIsRecoveredWithoutLoadingMixinClassAndAlwaysPasses() throws Exception {
        var original = new ClassNode();
        original.version = Opcodes.V17;
        original.access = Opcodes.ACC_PUBLIC;
        original.name = "fixture/ExternalMixin";
        original.superName = "java/lang/Object";
        var source = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "allow", "(Z)Z", null, null);
        source.visibleAnnotations = new ArrayList<>(List.of(new AnnotationNode(
                "Lcom/llamalad7/mixinextras/injector/v2/WrapWithCondition;")));
        original.methods.add(source);
        var writer = new ClassWriter(0);
        original.accept(writer);
        var resolver = new MixinInjectorMetadata(name -> {
            assertEquals("fixture.ExternalMixin", name);
            return writer.toByteArray();
        });
        var owner = sample();
        var handler = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "wrapWithCondition$abc$allow", "(Z)Z", null, null);
        var merged = new AnnotationNode("Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;");
        merged.values = new ArrayList<>(List.of("mixin", "fixture.ExternalMixin"));
        handler.visibleAnnotations = new ArrayList<>(List.of(merged));
        owner.methods.add(handler);
        var recovered = resolver.find(owner, handler);
        assertTrue(MixinInjectorMetadata.condition(recovered));
        VectorMixinNeutralizer.neutralize(handler, recovered, null);
        var type = define(owner);
        assertEquals(true, type.getMethod(handler.name, boolean.class).invoke(null, false));
        assertEquals(true, type.getMethod(handler.name, boolean.class).invoke(null, true));
    }

    @Test
    void redirectsReplayExactMethodAndFieldOperationsAndIgnoreCapturedTail() throws Exception {
        var baseline = sample();
        var woven = sample();
        addRedirect(baseline, woven, "maximum", "(III)I", "Ljava/lang/Math;max(II)I", -1);
        addRedirect(baseline, woven, "length", "(Ljava/lang/String;)I", "Ljava/lang/String;length()I", -1);
        addRedirect(baseline, woven, "readStatic", "()I", "L" + woven.name + ";count:I", Opcodes.GETSTATIC);
        addRedirect(baseline, woven, "writeStatic", "(I)V", "L" + woven.name + ";count:I", Opcodes.PUTSTATIC);
        addRedirect(baseline, woven, "readField", "(L" + woven.name + ";)I", "L" + woven.name + ";value:I", Opcodes.GETFIELD);
        addRedirect(baseline, woven, "writeField", "(L" + woven.name + ";I)V", "L" + woven.name + ";value:I", Opcodes.PUTFIELD);
        var type = define(woven);
        assertEquals(9, type.getMethod("maximum", int.class, int.class, int.class).invoke(null, 2, 9, 777));
        assertEquals(3, type.getMethod("length", String.class).invoke(null, "abc"));
        type.getMethod("writeStatic", int.class).invoke(null, 13);
        assertEquals(13, type.getMethod("readStatic").invoke(null));
        var instance = type.getConstructor().newInstance();
        type.getMethod("writeField", type, int.class).invoke(null, instance, 19);
        assertEquals(19, type.getMethod("readField", type).invoke(null, instance));
    }

    @Test
    void mismatchedAbiAndUnknownOperationAreNeverGuessed() throws Exception {
        var baseline = sample();
        var wrongAbi = new MethodNode(Opcodes.ACC_STATIC, "foreign", "(J)I", null, null);
        assertNull(VectorMixinNeutralizer.redirectOperation(baseline, wrongAbi,
                redirect("Ljava/lang/Math;max(II)I", -1)));
        var absent = new MethodNode(Opcodes.ACC_STATIC, "foreign", "(I)I", null, null);
        assertNull(VectorMixinNeutralizer.redirectOperation(baseline, absent,
                redirect("Ljava/lang/Math;abs(I)I", -1)));
    }

    public static class Sample {
        public static int count;
        public int value;

        public static int originalMax(int a, int b) {
            return Math.max(a, b);
        }

        public static int originalLength(String value) {
            return value.length();
        }

        public static int originalGetStatic() {
            return count;
        }

        public static void originalSetStatic(int value) {
            count = value;
        }

        public int originalGet() {
            return value;
        }

        public void originalSet(int value) {
            this.value = value;
        }
    }
}
