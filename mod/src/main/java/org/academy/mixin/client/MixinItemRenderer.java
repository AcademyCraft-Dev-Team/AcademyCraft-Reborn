package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.academy.api.client.render.state.CameraRenderState;
import org.academy.api.client.render.vfxgraph.shape.FirstPersonHandSurface;
import org.academy.api.client.render.vfxgraph.shape.ThirdPersonItemSurface;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;

@Mixin(ItemRenderer.class)
public abstract class MixinItemRenderer {
    @Unique
    private @Nullable List<BakedQuad> academy$quads;

    @WrapMethod(method = "render")
    private void academy$renderItem(ItemStack stack, ItemDisplayContext display, boolean left, PoseStack pose,
                                     MultiBufferSource buffers, int light, int overlay, BakedModel model,
                                     Operation<Void> original) {
        var previous = academy$quads;
        var thirdPerson = display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                || display == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
        academy$quads = display.firstPerson() || thirdPerson && ThirdPersonItemSurface.hasOwner()
                ? new ArrayList<>() : null;
        try {
            original.call(stack, display, left, pose, buffers, light, overlay, model);
        } finally {
            academy$quads = previous;
        }
    }

    @Inject(method = "renderQuadList", at = @At("HEAD"))
    private void academy$collectQuads(PoseStack ignoredPose, VertexConsumer ignoredConsumer, List<BakedQuad> quads,
                                      ItemStack ignoredStack, int ignoredLight, int ignoredOverlay, CallbackInfo ignoredCi) {
        if (academy$quads != null) academy$quads.addAll(quads);
    }

    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;popPose()V"))
    private void academy$captureItem(ItemStack ignoredStack, ItemDisplayContext display, boolean left, PoseStack pose,
                                      MultiBufferSource ignoredBuffers, int ignoredLight, int ignoredOverlay, BakedModel ignoredModel,
                                      CallbackInfo ignoredCi) {
        var quads = academy$quads;
        if (quads == null) return;
        if (display.firstPerson()) {
            var transform = CameraRenderState.current().viewRotationMatrix.mul(pose.last().pose());
            var arm = left ? HumanoidArm.LEFT : HumanoidArm.RIGHT;
            if (quads.isEmpty()) {
                FirstPersonHandSurface.addBox(arm, transform, 0.25F, 0.25F, 0.25F, 0.75F, 0.75F, 0.75F);
            } else {
                FirstPersonHandSurface.addItem(arm, transform, quads);
            }
        } else if (quads.isEmpty()) {
            ThirdPersonItemSurface.addBox(pose.last().pose(), 0.25F, 0.25F, 0.25F, 0.75F, 0.75F, 0.75F);
        } else {
            ThirdPersonItemSurface.addItem(pose.last().pose(), quads);
        }
    }
}
