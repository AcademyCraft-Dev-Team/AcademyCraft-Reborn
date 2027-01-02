package org.academy.hack.coremod.transform;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethodStage;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class VectorMixinWrapperTest {
    private static final String OPERATION = Type.getInternalName(Operation.class);

    private static void verifyMixed(boolean deniedOuter) throws Exception {
        var baseline = sample();
        var woven = sample();
        var allowed = handler(woven, "allowed", true);
        var denied = handler(woven, "denied", false);
        var inner = new WrapMethodStage.Wrapper(new WrapMethodStage.Vanilla(computeMethod(woven)),
                deniedOuter ? allowed : denied, Type.getObjectType(OPERATION), List.of());
        new WrapMethodStage.Wrapper(inner, deniedOuter ? denied : allowed,
                Type.getObjectType(OPERATION), List.of()).apply(woven, new LinkedHashSet<>());
        assertTrue(VectorMixinNeutralizer.reachable(woven, Set.of(allowed.name + allowed.desc))
                .contains("compute(I)I"), "INDY operation bridges must retain authorized reachability");
        assertTrue(VectorMixinIntegrity.restore(baseline, woven, "owned.Fixture"::equals) > 0);
        var type = define(woven);
        assertEquals(22, type.getMethod("compute", int.class).invoke(null, 7));
        assertEquals(1, type.getField("count").get(null));
    }

    private static MethodNode handler(ClassNode owner, String name, boolean allowed) {
        var method = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, name, "(IL" + OPERATION + ";)I", null, null);
        VectorMixinNeutralizer.neutralize(method);
        InsnList entry = new InsnList();
        entry.add(new FieldInsnNode(Opcodes.GETSTATIC, owner.name, "count", "I"));
        entry.add(new LdcInsnNode(allowed ? 1 : 1000));
        entry.add(new InsnNode(Opcodes.IADD));
        entry.add(new FieldInsnNode(Opcodes.PUTSTATIC, owner.name, "count", "I"));
        method.instructions.insert(entry);
        var modifier = new InsnList();
        modifier.add(new LdcInsnNode(allowed ? 10 : 1000));
        modifier.add(new InsnNode(Opcodes.IADD));
        method.instructions.insertBefore(method.instructions.getLast(), modifier);
        var annotation = new AnnotationNode("Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;");
        annotation.values = new ArrayList<>(List.of("mixin", allowed ? "owned.Fixture" : "external.Fixture"));
        method.visibleAnnotations = new ArrayList<>(List.of(annotation));
        owner.methods.add(method);
        return method;
    }

    private static ClassNode sample() throws Exception {
        var node = new ClassNode();
        try (var stream = Objects.requireNonNull(Sample.class.getResourceAsStream("VectorMixinWrapperTest$Sample.class"))) {
            new ClassReader(stream).accept(node, 0);
        }
        node.nestHostClass = null;
        return node;
    }

    private static MethodNode computeMethod(ClassNode node) {
        return node.methods.stream().filter(method -> method.name.equals("compute")).findFirst().orElseThrow();
    }

    private static Class<?> define(ClassNode node) {
        var writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        byte[] bytes = writer.toByteArray();
        return new ClassLoader(VectorMixinWrapperTest.class.getClassLoader()) {
            Class<?> define() {
                return defineClass(node.name.replace('/', '.'), bytes, 0, bytes.length);
            }
        }.define();
    }

    @Test
    void deniedOuterWrapperPreservesAuthorizedInnerWrapper() throws Exception {
        verifyMixed(true);
    }

    @Test
    void deniedInnerWrapperPreservesAuthorizedOuterWrapper() throws Exception {
        verifyMixed(false);
    }

    @Test
    void forwardsWideAndReferenceArgumentsButNotCapturedTrailingArguments() throws Exception {
        var woven = sample();
        String descriptor = "(JDLjava/lang/String;L" + OPERATION + ";I)D";
        var handler = new MethodNode(Opcodes.ACC_PUBLIC, "wide", descriptor, null, null);
        handler.tryCatchBlocks = null;
        woven.methods.add(handler);
        VectorMixinNeutralizer.neutralize(handler);
        var type = define(woven);
        AtomicInteger calls = new AtomicInteger();
        Operation<Double> operation = args -> {
            assertArrayEquals(new Object[]{12L, 0.5D, "forwarded"}, args);
            calls.incrementAndGet();
            return 12.5D;
        };
        Object instance = type.getConstructor().newInstance();
        assertEquals(12.5D, type.getMethod("wide", long.class, double.class, String.class, Operation.class, int.class)
                .invoke(instance, 12L, 0.5D, "forwarded", operation, 999));
        assertEquals(1, calls.get());
    }

    @Test
    void forwardsVoidOperationsAndArrayResults() throws Exception {
        var woven = sample();
        var empty = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "empty", "(L" + OPERATION + ";)V", null, null);
        var array = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "array", "([IL" + OPERATION + ";)[I", null, null);
        woven.methods.add(empty);
        woven.methods.add(array);
        VectorMixinNeutralizer.neutralize(empty);
        VectorMixinNeutralizer.neutralize(array);
        var type = define(woven);
        AtomicInteger calls = new AtomicInteger();
        Operation<@Nullable Void> voidOperation = args -> {
            assertEquals(0, args.length);
            calls.incrementAndGet();
            return null;
        };
        type.getMethod("empty", Operation.class).invoke(null, voidOperation);
        int[] value = {1, 2, 3};
        Operation<int[]> arrayOperation = args -> {
            assertSame(value, args[0]);
            return (int[]) args[0];
        };
        assertSame(value, type.getMethod("array", int[].class, Operation.class).invoke(null, value, arrayOperation));
        assertEquals(1, calls.get());
    }

    @Test
    void primitiveOperationResultsUseMatchingUnboxMethods() throws Exception {
        Type[] types = {Type.BOOLEAN_TYPE, Type.BYTE_TYPE, Type.CHAR_TYPE, Type.SHORT_TYPE,
                Type.INT_TYPE, Type.LONG_TYPE, Type.FLOAT_TYPE, Type.DOUBLE_TYPE};
        Object[] values = {true, (byte) 2, 'a', (short) 3, 4, 5L, 6F, 7D};
        var woven = sample();
        for (int i = 0; i < types.length; i++) {
            var handler = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "primitive" + i,
                    "(L" + OPERATION + ";)" + types[i].getDescriptor(), null, null);
            woven.methods.add(handler);
            VectorMixinNeutralizer.neutralize(handler);
        }
        var type = define(woven);
        for (int i = 0; i < types.length; i++) {
            Object value = values[i];
            Operation<Object> operation = args -> value;
            assertEquals(value, type.getMethod("primitive" + i, Operation.class).invoke(null, operation));
        }
    }

    public static class Sample {
        public static int count;

        public static int compute(int value) {
            return value + 5;
        }
    }
}
