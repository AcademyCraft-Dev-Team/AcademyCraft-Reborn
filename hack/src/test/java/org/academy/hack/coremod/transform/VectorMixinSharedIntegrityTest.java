package org.academy.hack.coremod.transform;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethodStage;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VectorMixinSharedIntegrityTest {
    private static final String SOURCE = "Lnet/minecraft/world/damagesource/DamageSource;";
    private static final String OPERATION = Type.getInternalName(Operation.class);
    private static final String GATE = "org/academy/internal/common/authority/VectorIntegrityRuntime";

    private static MethodNode callback(ClassNode owner, String name, int amount, boolean allowed) {
        var result = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, name, "()V", null, null);
        result.instructions.add(counter(owner, amount));
        result.instructions.add(new InsnNode(Opcodes.RETURN));
        result.visibleAnnotations = new ArrayList<>(List.of(merged(allowed)));
        owner.methods.add(result);
        return result;
    }

    private static MethodNode wrapper(ClassNode owner, String name, boolean allowed) {
        var result = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, name,
                "(" + SOURCE + "IL" + OPERATION + ";)I", null, null);
        VectorMixinNeutralizer.neutralize(result);
        result.instructions.insert(counter(owner, allowed ? 1 : 1000));
        var modifier = new InsnList();
        modifier.add(new LdcInsnNode(allowed ? 10 : 1000));
        modifier.add(new InsnNode(Opcodes.IADD));
        result.instructions.insertBefore(result.instructions.getLast(), modifier);
        result.visibleAnnotations = new ArrayList<>(List.of(merged(allowed)));
        owner.methods.add(result);
        return result;
    }

    private static InsnList counter(ClassNode owner, int amount) {
        var code = new InsnList();
        code.add(new FieldInsnNode(Opcodes.GETSTATIC, owner.name, "count", "I"));
        code.add(new LdcInsnNode(amount));
        code.add(new InsnNode(Opcodes.IADD));
        code.add(new FieldInsnNode(Opcodes.PUTSTATIC, owner.name, "count", "I"));
        return code;
    }

    private static AnnotationNode merged(boolean allowed) {
        var annotation = new AnnotationNode("Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;");
        annotation.values = new ArrayList<>(List.of("mixin", allowed ? "owned.Fixture" : "external.Fixture"));
        return annotation;
    }

    private static ClassNode sample() throws Exception {
        var result = new ClassNode();
        try (var stream = Objects.requireNonNull(Sample.class.getResourceAsStream("VectorMixinSharedIntegrityTest$Sample.class"))) {
            new ClassReader(stream).accept(result, 0);
        }
        result.nestHostClass = null;
        method(result, "compute").desc = "(" + SOURCE + "I)I";
        return result;
    }

    private static MethodNode method(ClassNode owner, String name) {
        return owner.methods.stream().filter(method -> method.name.equals(name)).findFirst().orElseThrow();
    }

    private static AbstractInsnNode returnInstruction(MethodNode method) {
        for (var instruction : method.instructions) if (instruction.getOpcode() == Opcodes.RETURN) return instruction;
        throw new IllegalArgumentException("Fixture has no void return");
    }

    private static Class<?> define(ClassNode owner) {
        for (var method : owner.methods) {
            method.desc = objectDescriptor(method.desc);
            for (var instruction : method.instructions) {
                if (instruction instanceof MethodInsnNode call) {
                    call.desc = objectDescriptor(call.desc);
                    if (call.owner.equals(GATE)) {
                        call.owner = owner.name;
                        call.name = "gate";
                    }
                } else if (instruction instanceof TypeInsnNode type) {
                    if (type.desc.equals(Type.getType(SOURCE).getInternalName())) type.desc = "java/lang/Object";
                } else if (instruction instanceof InvokeDynamicInsnNode dynamic) {
                    dynamic.desc = objectDescriptor(dynamic.desc);
                    for (int i = 0; i < dynamic.bsmArgs.length; i++) {
                        Object argument = dynamic.bsmArgs[i];
                        if (argument instanceof Handle handle) dynamic.bsmArgs[i] = new Handle(handle.getTag(),
                                handle.getOwner(), handle.getName(), objectDescriptor(handle.getDesc()), handle.isInterface());
                        else if (argument instanceof Type type)
                            dynamic.bsmArgs[i] = Type.getType(objectDescriptor(type.getDescriptor()));
                    }
                }
            }
        }
        var writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        owner.accept(writer);
        byte[] bytes = writer.toByteArray();
        return new ClassLoader(VectorMixinSharedIntegrityTest.class.getClassLoader()) {
            Class<?> define() {
                return defineClass(owner.name.replace('/', '.'), bytes, 0, bytes.length);
            }
        }.define();
    }

    private static String objectDescriptor(String value) {
        return value.replace(SOURCE, "Ljava/lang/Object;");
    }

    @Test
    void protectedBranchKeepsOwnedCallbacksAndIsolatesForeignFallbackHelpers() throws Exception {
        var baseline = sample();
        var woven = sample();
        var allowed = callback(woven, "allowed", 1, true);
        var denied = callback(woven, "denied", 1000, false);
        for (String name : List.of("compute", "ungated")) {
            var calls = new InsnList();
            calls.add(new MethodInsnNode(Opcodes.INVOKESTATIC, woven.name, allowed.name, allowed.desc, false));
            calls.add(new MethodInsnNode(Opcodes.INVOKESTATIC, woven.name, denied.name, denied.desc, false));
            method(woven, name).instructions.insert(calls);
        }
        assertTrue(VectorMixinIntegrity.restore(baseline, woven, "owned.Fixture"::equals) > 0);
        var type = define(woven);
        assertEquals(12, type.getMethod("compute", Object.class, int.class).invoke(null, new Object(), 7));
        assertEquals(1, type.getField("count").get(null));
        type.getField("count").set(null, 0);
        assertEquals(12, type.getMethod("compute", Object.class, int.class).invoke(null, null, 7));
        assertEquals(1001, type.getField("count").get(null));
        type.getField("count").set(null, 0);
        assertEquals(12, type.getMethod("ungated", int.class).invoke(null, 7));
        assertEquals(1, type.getField("count").get(null), "a gated sibling must not leave foreign helpers active");
        type.getMethod("denied").invoke(null);
        assertEquals(1, type.getField("count").get(null), "the public ABI must expose only the revoked handler");
    }

    @Test
    void sharedNestedWrapperRetainsBothOrdinaryExtensionsAndOnlyAuthorizedProtectedExtension() throws Exception {
        for (boolean deniedOuter : new boolean[]{false, true}) {
            var baseline = sample();
            var woven = sample();
            var allowed = wrapper(woven, "allowed", true);
            var denied = wrapper(woven, "denied", false);
            var inner = new WrapMethodStage.Wrapper(new WrapMethodStage.Vanilla(method(woven, "compute")),
                    deniedOuter ? allowed : denied, Type.getObjectType(OPERATION), List.of());
            new WrapMethodStage.Wrapper(inner, deniedOuter ? denied : allowed,
                    Type.getObjectType(OPERATION), List.of()).apply(woven, new LinkedHashSet<>());
            assertTrue(VectorMixinIntegrity.restore(baseline, woven, "owned.Fixture"::equals) > 0);
            var type = define(woven);
            assertEquals(22, type.getMethod("compute", Object.class, int.class).invoke(null, new Object(), 7));
            assertEquals(1, type.getField("count").get(null));
            type.getField("count").set(null, 0);
            assertEquals(1022, type.getMethod("compute", Object.class, int.class).invoke(null, null, 7));
            assertEquals(1001, type.getField("count").get(null));
        }
    }

    @Test
    void foreignFieldInitializerIsRevokedWithoutRemovingFieldAbi() throws Exception {
        var baseline = sample();
        var woven = sample();
        var field = new FieldNode(Opcodes.ACC_PUBLIC, "foreignField", "I", null, null);
        field.visibleAnnotations = new ArrayList<>(List.of(merged(false)));
        woven.fields.add(field);
        var constructor = method(woven, "<init>");
        var initializer = new InsnList();
        initializer.add(new VarInsnNode(Opcodes.ALOAD, 0));
        initializer.add(new LdcInsnNode(123));
        initializer.add(new FieldInsnNode(Opcodes.PUTFIELD, woven.name, field.name, field.desc));
        initializer.add(new LdcInsnNode(1000));
        initializer.add(new FieldInsnNode(Opcodes.PUTSTATIC, woven.name, "count", "I"));
        constructor.instructions.insertBefore(returnInstruction(constructor), initializer);
        assertTrue(VectorMixinIntegrity.restore(baseline, woven, ignored -> false) > 0);
        var type = define(woven);
        Object instance = type.getConstructor().newInstance();
        assertEquals(0, type.getField("foreignField").get(instance));
        assertEquals(0, type.getField("count").get(null));
    }

    @Test
    void mixedConstantInitializersPreserveAuthorizedFieldValue() throws Exception {
        var baseline = sample();
        var woven = sample();
        var constructor = method(woven, "<init>");
        for (boolean allowed : new boolean[]{true, false}) {
            var field = new FieldNode(Opcodes.ACC_PUBLIC, allowed ? "ownedField" : "foreignField", "I", null, null);
            field.visibleAnnotations = new ArrayList<>(List.of(merged(allowed)));
            woven.fields.add(field);
            var initializer = new InsnList();
            initializer.add(new VarInsnNode(Opcodes.ALOAD, 0));
            initializer.add(new LdcInsnNode(allowed ? 17 : 999));
            initializer.add(new FieldInsnNode(Opcodes.PUTFIELD, woven.name, field.name, field.desc));
            constructor.instructions.insertBefore(returnInstruction(constructor), initializer);
        }
        assertTrue(VectorMixinIntegrity.restore(baseline, woven, "owned.Fixture"::equals) > 0);
        var type = define(woven);
        Object instance = type.getConstructor().newInstance();
        assertEquals(17, type.getField("ownedField").get(instance));
        assertEquals(0, type.getField("foreignField").get(instance));
    }

    public static class Sample {
        public static int count;

        public static boolean gate(@Nullable Object source) {
            return source != null;
        }

        public static int compute(Object source, int value) {
            return value + 5;
        }

        public static int ungated(int value) {
            return value + 5;
        }
    }
}
