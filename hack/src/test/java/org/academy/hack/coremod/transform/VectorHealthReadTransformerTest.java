package org.academy.hack.coremod.transform;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class VectorHealthReadTransformerTest {
    @Test
    void guardsEveryParentHealthReturn() {
        var owner = new ClassNode();
        owner.name = "net/minecraft/world/entity/LivingEntity";
        var getter = new MethodNode(Opcodes.ACC_PUBLIC, "getHealth", "()F", null, null);
        getter.instructions.add(new InsnNode(Opcodes.FCONST_0));
        getter.instructions.add(new InsnNode(Opcodes.FRETURN));
        getter.instructions.add(new InsnNode(Opcodes.FCONST_1));
        getter.instructions.add(new InsnNode(Opcodes.FRETURN));
        getter.maxLocals = 1;
        getter.maxStack = 1;
        owner.methods.add(getter);

        VectorHealthReadTransformer.apply(owner);

        var guards = 0;
        for (var instruction : getter.instructions) {
            if (!(instruction instanceof MethodInsnNode call)) continue;
            assertEquals("guardFinalHealthRead", call.name);
            assertEquals("(Lnet/minecraft/world/entity/LivingEntity;F)F", call.desc);
            assertEquals(Opcodes.INVOKESTATIC, call.getOpcode());
            guards++;
        }
        assertEquals(2, guards);
    }

    @Test
    void installsReadGuardActivationHookOnLedger() {
        var ledger = new ClassNode();
        ledger.name = VectorHealthReadTransformer.LEDGER;
        var marker = new MethodNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "markReadGuardActive", "()V", null, null);
        marker.instructions.add(new InsnNode(Opcodes.RETURN));
        ledger.methods.add(marker);

        VectorHealthReadTransformer.apply(ledger);

        var clinit = ledger.methods.stream().filter(m -> m.name.equals("<clinit>")).findFirst().orElseThrow();
        var calls = 0;
        for (var instruction : clinit.instructions) {
            if (instruction instanceof MethodInsnNode call
                    && call.owner.equals(VectorHealthReadTransformer.LEDGER)
                    && call.name.equals("markReadGuardActive")) {
                calls++;
            }
        }
        assertEquals(1, calls);
    }

    @Test
    void failsWhenMinecraftChangesTheParentGetter() {
        var empty = new ClassNode();
        empty.name = "net/minecraft/world/entity/LivingEntity";
        assertThrows(IllegalStateException.class, () -> VectorHealthReadTransformer.apply(empty));
    }
}
