package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.Entity;
import org.academy.api.client.render.AvatarBackPose;
import org.academy.internal.client.animation.EntityRenderContext;
import org.academy.internal.client.animation.GeckoPlayerModelAdapter;
import org.academy.internal.client.render.overlay.WorldLineOverlayPass;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

@Mixin(value = GeoEntityRenderer.class, remap = false)
public abstract class MixinGeoEntityRenderer {
    @WrapOperation(method = "renderRecursively(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/entity/Entity;Lsoftware/bernie/geckolib/cache/object/GeoBone;Lnet/minecraft/client/renderer/RenderType;Lnet/minecraft/client/renderer/MultiBufferSource;Lcom/mojang/blaze3d/vertex/VertexConsumer;ZFIII)V",
            at = @At(value = "INVOKE",
                    target = "Lsoftware/bernie/geckolib/util/RenderUtil;prepMatrixForBone(Lcom/mojang/blaze3d/vertex/PoseStack;Lsoftware/bernie/geckolib/cache/object/GeoBone;)V"))
    private void academy$applyPlayerBone(PoseStack poses, GeoBone bone, Operation<Void> original,
                                         @Local(argsOnly = true) Entity entity, @Local(argsOnly = true) boolean reRender) {
        if (!(entity instanceof AbstractClientPlayer player) || EntityRenderContext.isInventoryPreview(player)) {
            original.call(poses, bone);
            return;
        }
        if (!GeckoPlayerModelAdapter.applyFlightBone(poses, player, bone)) original.call(poses, bone);
        if (reRender || !"body".equals(bone.getName())
                || !WorldLineOverlayPass.collectingEntities()) return;
        var torso = new Matrix4f(poses.last().pose()).translate(0, bone.getPivotY() / 16, 0).scale(-1, -1, 1);
        AvatarBackPose.captureTorso(player.getId(), torso);
    }
}
