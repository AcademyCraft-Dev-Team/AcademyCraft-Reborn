package org.academy.mixin.plugin;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ViltrumitePoseResetTest {
    @Test
    void guardsOnlyThePassiveFlightResetAndKeepsTheOriginalCrouchCheck() {
        var model = new ClassNode();
        model.superName = "net/minecraft/client/model/HumanoidModel";
        var core = handler("dev.baranhan.viltrumitecore.client.mixin.PunchModelMixin");
        var flight = handler("dev.baranhan.viltrumiteflight.client.mixin.PlayerModelMixin");
        model.methods.add(core);
        model.methods.add(flight);

        MixinPlugin.guardViltrumitePoseReset(model);
        MixinPlugin.guardViltrumitePoseReset(model);

        assertEquals(3, core.instructions.size());
        assertEquals(7, flight.instructions.size());
        assertEquals("isCrouching", assertInstanceOf(MethodInsnNode.class, flight.instructions.get(1)).name);
        var guard = assertInstanceOf(MethodInsnNode.class, flight.instructions.get(4));
        assertEquals(model.superName, guard.owner);
        assertEquals("academy$protectPlayerPose", guard.name);
        assertEquals(Opcodes.IOR, flight.instructions.get(5).getOpcode());
        assertEquals(Opcodes.ISTORE, flight.instructions.get(6).getOpcode());
    }

    private static MethodNode handler(String mixin) {
        var method = new MethodNode(Opcodes.ACC_PRIVATE, "handler$test$onSetAngles",
                "(Lnet/minecraft/world/entity/LivingEntity;FFFFFLorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V",
                null, null);
        var merged = new AnnotationNode("Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;");
        merged.visit("mixin", mixin);
        method.visibleAnnotations = List.of(merged);
        method.instructions.add(new VarInsnNode(Opcodes.ALOAD, 1));
        method.instructions.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "net/minecraft/world/entity/LivingEntity", "isCrouching", "()Z"));
        method.instructions.add(new VarInsnNode(Opcodes.ISTORE, 9));
        return method;
    }
}
