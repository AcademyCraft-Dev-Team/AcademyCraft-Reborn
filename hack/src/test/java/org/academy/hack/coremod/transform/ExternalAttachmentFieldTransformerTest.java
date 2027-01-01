package org.academy.hack.coremod.transform;

import org.academy.internal.common.ability.accelerator.reflection.ExternalAttachmentFields;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ExternalAttachmentFieldTransformerTest {
    private static final String STORAGE_NAME = "com/example/fixture/LivingProps";
    private static final String READER_NAME = "com/example/fixture/EntityEffectHandler";
    private static final String HOLDER_NAME = "com/example/fixture/ModAttachments";
    private static final String GUARD_OWNER =
            "org/academy/internal/common/ability/accelerator/reflection/ExternalAttachmentFields";

    private static ClassNode readNode(byte[] bytes) {
        var node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static byte[] writeClass(ClassNode node) {
        var writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        node.accept(writer);
        return writer.toByteArray();
    }

    private static List<String> guardCalls(ClassNode node) {
        var calls = new ArrayList<String>();
        for (var method : node.methods) {
            for (var insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && call.owner.equals(GUARD_OWNER)) {
                    calls.add(call.name + ":" + call.desc);
                }
            }
        }
        return calls;
    }

    private static byte[] buildAttachmentHolderClass() {
        var cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, HOLDER_NAME, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "LIVING_PROPS",
                "Lnet/neoforged/neoforge/attachment/AttachmentType;",
                "Lnet/neoforged/neoforge/attachment/AttachmentType<L" + STORAGE_NAME + ";>;", null).visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildStorageClass() {
        var cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, STORAGE_NAME, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PUBLIC, "radiation", "D", null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "tier", "B", null, null).visitEnd();

        var init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitInsn(Opcodes.DCONST_0);
        init.visitFieldInsn(Opcodes.PUTFIELD, STORAGE_NAME, "radiation", "D");
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitInsn(Opcodes.ICONST_5);
        init.visitFieldInsn(Opcodes.PUTFIELD, STORAGE_NAME, "tier", "B");
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        var getRad = cw.visitMethod(Opcodes.ACC_PUBLIC, "getRadiation", "()D", null, null);
        getRad.visitCode();
        getRad.visitVarInsn(Opcodes.ALOAD, 0);
        getRad.visitFieldInsn(Opcodes.GETFIELD, STORAGE_NAME, "radiation", "D");
        getRad.visitInsn(Opcodes.DRETURN);
        getRad.visitMaxs(0, 0);
        getRad.visitEnd();

        var getTier = cw.visitMethod(Opcodes.ACC_PUBLIC, "getTier", "()B", null, null);
        getTier.visitCode();
        getTier.visitVarInsn(Opcodes.ALOAD, 0);
        getTier.visitFieldInsn(Opcodes.GETFIELD, STORAGE_NAME, "tier", "B");
        getTier.visitInsn(Opcodes.IRETURN);
        getTier.visitMaxs(0, 0);
        getTier.visitEnd();

        var addRad = cw.visitMethod(Opcodes.ACC_PUBLIC, "addRadiation", "(D)V", null, null);
        addRad.visitCode();
        addRad.visitVarInsn(Opcodes.ALOAD, 0);
        addRad.visitVarInsn(Opcodes.ALOAD, 0);
        addRad.visitFieldInsn(Opcodes.GETFIELD, STORAGE_NAME, "radiation", "D");
        addRad.visitVarInsn(Opcodes.DLOAD, 1);
        addRad.visitInsn(Opcodes.DADD);
        addRad.visitFieldInsn(Opcodes.PUTFIELD, STORAGE_NAME, "radiation", "D");
        addRad.visitInsn(Opcodes.RETURN);
        addRad.visitMaxs(0, 0);
        addRad.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildExternalReaderClass() {
        var cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, READER_NAME, null, "java/lang/Object", null);
        var read = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "readRadiation",
                "(L" + STORAGE_NAME + ";)D", null, null);
        read.visitCode();
        read.visitVarInsn(Opcodes.ALOAD, 0);
        read.visitFieldInsn(Opcodes.GETFIELD, STORAGE_NAME, "radiation", "D");
        read.visitInsn(Opcodes.DRETURN);
        read.visitMaxs(0, 0);
        read.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    @Test
    void transformsBothPutFieldAndGetFieldAcrossStorageAndExternalReader() throws Exception {
        byte[] holderBytes = buildAttachmentHolderClass();
        byte[] storageBytes = buildStorageClass();
        byte[] readerBytes = buildExternalReaderClass();

        var index = new ExternalAttachmentFieldIndex();
        index.inspect(holderBytes, new String(holderBytes, StandardCharsets.ISO_8859_1));
        index.inspect(storageBytes, new String(storageBytes, StandardCharsets.ISO_8859_1));
        index.inspect(readerBytes, new String(readerBytes, StandardCharsets.ISO_8859_1));

        assertTrue(index.targets().contains(STORAGE_NAME), "Storage class must be targeted");
        assertTrue(index.targets().contains(READER_NAME), "External reader class must be targeted");

        var storageNode = readNode(storageBytes);
        int storageChanged = ExternalAttachmentFieldTransformer.apply(storageNode, index);
        assertTrue(storageChanged >= 3, "Expected Storage binding + PUTFIELD + GETFIELD instrumentation");
        assertTrue(guardCalls(storageNode).contains("guardWrite:(Ljava/lang/Object;Ljava/lang/String;DD)D"));
        assertTrue(guardCalls(storageNode).contains("guardRead:(Ljava/lang/Object;Ljava/lang/String;D)D"));
        assertTrue(guardCalls(storageNode).contains("guardRead:(Ljava/lang/Object;Ljava/lang/String;I)I"));

        var readerNode = readNode(readerBytes);
        int readerChanged = ExternalAttachmentFieldTransformer.apply(readerNode, index);
        assertEquals(1, readerChanged, "External GETFIELD reader must be instrumented");
        assertTrue(guardCalls(readerNode).contains("guardRead:(Ljava/lang/Object;Ljava/lang/String;D)D"));
        assertEquals(0, ExternalAttachmentFieldTransformer.apply(storageNode, index));
        assertEquals(0, ExternalAttachmentFieldTransformer.apply(readerNode, index));

        byte[] transformedStorage = writeClass(storageNode);
        byte[] transformedReader = writeClass(readerNode);

        var loader = new ByteArrayLoader(getClass().getClassLoader());
        Class<?> storageClass = loader.define(STORAGE_NAME.replace('/', '.'), transformedStorage);
        Class<?> readerClass = loader.define(READER_NAME.replace('/', '.'), transformedReader);

        Object instance = storageClass.getDeclaredConstructor().newInstance();
        assertInstanceOf(ExternalAttachmentFields.Storage.class, instance);

        assertEquals(0.0, (double) storageClass.getMethod("getRadiation").invoke(instance));
        assertEquals((byte) 5, (byte) storageClass.getMethod("getTier").invoke(instance));
        storageClass.getMethod("addRadiation", double.class).invoke(instance, 800.0);
        assertEquals(800.0, (double) storageClass.getMethod("getRadiation").invoke(instance));
        assertEquals(800.0, (double) readerClass.getMethod("readRadiation", storageClass).invoke(null, instance));
        var npe = assertThrows(InvocationTargetException.class,
                () -> readerClass.getMethod("readRadiation", storageClass).invoke(null, new @Nullable Object[]{null}));
        assertInstanceOf(NullPointerException.class, npe.getCause());
    }

    private static final class ByteArrayLoader extends ClassLoader {
        ByteArrayLoader(ClassLoader parent) {
            super(parent);
        }

        Class<?> define(String name, byte[] bytes) {
            return defineClass(name, bytes, 0, bytes.length);
        }
    }
}
