package org.academy.hack.coremod.transform;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

class ExternalVitalQueryTransformerTest {
    private static final String SOURCE = "Lnet/minecraft/world/damagesource/DamageSource;";
    private static final String PLAYER = "Lnet/minecraft/server/level/ServerPlayer;";
    private static final String ARGS = "(Lnet/minecraft/server/level/ServerLevel;" + SOURCE;
    private static final String CALLBACK = "org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable";
    private static final String DESC = ARGS + "L" + CALLBACK + ";)V";

    private static ClassNode woven(String query, String operation, int result) {
        var owner = new ClassNode();
        owner.name = "net/minecraft/world/entity/player/Player";
        var entry = new MethodNode(ACC_PUBLIC, query, ARGS + ")Z", null, null);
        entry.visitMethodInsn(INVOKEVIRTUAL, owner.name, "merged", DESC, false);
        owner.methods.add(entry);
        var handler = new MethodNode(ACC_PRIVATE, "merged", DESC, null, null);
        handler.visitVarInsn(ALOAD, 0);
        handler.visitInsn(ACONST_NULL);
        handler.visitVarInsn(ALOAD, 2);
        handler.visitMethodInsn(INVOKESTATIC, Type.getInternalName(ExternalVitalFlowIndexTest.Commands.class), operation,
                "(" + PLAYER + PLAYER + SOURCE + ")V", false);
        handler.visitVarInsn(ALOAD, 3);
        handler.visitInsn(result);
        handler.visitMethodInsn(INVOKESTATIC, "java/lang/Boolean", "valueOf", "(Z)Ljava/lang/Boolean;", false);
        handler.visitMethodInsn(INVOKEVIRTUAL, CALLBACK, "setReturnValue", "(Ljava/lang/Object;)V", false);
        handler.visitInsn(RETURN);
        handler.visitMaxs(3, 4);
        owner.methods.add(handler);
        return owner;
    }

    @Test
    void guardsOnlyProvenRejectionsAndPreservesTheCallbackReturn() throws IOException {
        var index = new ExternalVitalFlowIndex();
        for (var fixture : new Class<?>[]{ExternalVitalFlowIndexTest.Storage.class, ExternalVitalFlowIndexTest.Commands.class}) {
            try (var stream = Objects.requireNonNull(fixture.getResourceAsStream("/" + Type.getInternalName(fixture) + ".class"))) {
                var bytes = stream.readAllBytes();
                index.inspect(bytes, new String(bytes, StandardCharsets.ISO_8859_1));
            }
        }
        index.finish();
        var owner = woven("isInvulnerableTo", "capped", ICONST_1);
        assertEquals(1, ExternalVitalQueryTransformer.apply(owner, index));
        assertEquals(0, ExternalVitalQueryTransformer.apply(owner, index));
        var operations = StreamSupport.stream(owner.methods.getLast().instructions.spliterator(), false)
                .filter(MethodInsnNode.class::isInstance).map(MethodInsnNode.class::cast).toList();
        assertEquals("blockRejectedHit", operations.getFirst().name);
        assertEquals("capped", operations.get(1).name);
        assertEquals("setReturnValue", operations.getLast().name);
        var gate = assertInstanceOf(JumpInsnNode.class, operations.getFirst().getNext());
        assertEquals(IFNE, gate.getOpcode());
        assertSame(operations.get(1).getNext(), gate.label);
        assertEquals(0, ExternalVitalQueryTransformer.apply(woven("other", "capped", ICONST_1), index));
        assertEquals(0, ExternalVitalQueryTransformer.apply(woven("isInvulnerableTo", "sync", ICONST_1), index));
        assertEquals(0, ExternalVitalQueryTransformer.apply(woven("isInvulnerableTo", "capped", ICONST_0), index));
    }
}
