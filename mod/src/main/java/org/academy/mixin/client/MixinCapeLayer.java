package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.entity.layers.CapeLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.academy.internal.client.animation.GeckoPlayerModelAdapter;
import org.academy.internal.client.animation.WingFlightAnimationClient;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(CapeLayer.class)
abstract class MixinCapeLayer {
    @WrapOperation(method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/AvatarRenderState;FF)V",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(FFF)V"))
    private void academy$rotateChestplateOffset(PoseStack pose, float x, float y, float z, Operation<Void> original,
                                                @Local(argsOnly = true) AvatarRenderState state) {
        var bones = WingFlightAnimationClient.bonePose(state);
        if (bones == null) {
            original.call(pose, x, y, z);
            return;
        }
        var offset = GeckoPlayerModelAdapter.applyTorso(new Matrix4f(), bones)
                .transformDirection(new Vector3f(x, y, z));
        original.call(pose, offset.x, offset.y, offset.z);
    }
}
