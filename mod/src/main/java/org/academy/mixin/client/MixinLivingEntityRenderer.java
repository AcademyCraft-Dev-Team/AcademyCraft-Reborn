package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.PlayerItemInHandLayer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.core.Direction;
import net.minecraft.util.FastColor.ARGB32;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.client.render.state.ArmedEntityRenderState;
import org.academy.api.client.render.state.AvatarRenderState;
import org.academy.api.client.render.state.LivingEntityRenderState;
import org.academy.api.client.render.state.SubmitNodeCollector;
import org.academy.internal.client.animation.EntityRenderContext;
import org.academy.internal.client.renderer.entity.layers.quantum.QuantumInterferenceLayer;
import org.academy.internal.common.ability.electromaster.skills.lv5.ForcedEvolution;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntityRenderer.class)
public abstract class MixinLivingEntityRenderer {
    @Unique
    private static final String academy$render = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V";

    @Unique
    private static boolean academy$masked(Entity entity) {
        return !EntityRenderContext.isInventoryPreview(entity)
                && EntityRenderContext.current(entity) instanceof AvatarRenderState avatar
                && ForcedEvolution.Client.masked(avatar);
    }

    @Inject(method = "getRenderType", at = @At("HEAD"), cancellable = true)
    private void academy$maskAvatar(LivingEntity entity, boolean visible, boolean transparent, boolean glowing,
                                    CallbackInfoReturnable<RenderType> cir) {
        if (academy$masked(entity)) cir.setReturnValue(null);
    }

    @Inject(method = academy$render, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/model/EntityModel;setupAnim(Lnet/minecraft/world/entity/Entity;FFFFF)V",
            shift = At.Shift.AFTER))
    private void academy$submitMask(LivingEntity entity, float yaw, float partialTick, PoseStack pose,
                                    MultiBufferSource buffers, int light, CallbackInfo ci) {
        if (!EntityRenderContext.isInventoryPreview(entity)
                && EntityRenderContext.current(entity) instanceof AvatarRenderState avatar && ForcedEvolution.Client.masked(avatar)) {
            ForcedEvolution.Client.submitMask(avatar, pose, new SubmitNodeCollector(buffers));
        }
    }

    @WrapWithCondition(method = academy$render, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/layers/RenderLayer;render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/world/entity/Entity;FFFFFF)V"))
    private boolean academy$filterMaskLayer(RenderLayer<?, ?> layer, PoseStack pose, MultiBufferSource buffers,
                                            int light, Entity entity, float walk, float speed, float tick,
                                            float age, float yaw, float pitch) {
        return !academy$masked(entity) || layer instanceof PlayerItemInHandLayer;
    }

    @WrapMethod(method = academy$render)
    private void academy$renderLiving(LivingEntity entity, float yaw, float partialTick, PoseStack pose,
                                       MultiBufferSource buffers, int light, Operation<Void> original) {
        if (EntityRenderContext.current(entity) != null) {
            original.call(entity, yaw, partialTick, pose, buffers, light);
            return;
        }
        try (var context = new EntityRenderContext(entity, partialTick, light)) {
            original.call(entity, yaw, context.state.partialTick, pose, buffers, light);
        }
    }

    @ModifyExpressionValue(method = academy$render, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;getBob(Lnet/minecraft/world/entity/LivingEntity;F)F"))
    private float academy$sampleAge(float vanilla, @Local(argsOnly = true) LivingEntity entity) {
        var state = EntityRenderContext.current(entity);
        if (state == null || state.ageInTicks == entity.tickCount + state.partialTick) return vanilla;
        return state.ageInTicks;
    }

    @ModifyExpressionValue(method = academy$render, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;getAttackAnim(Lnet/minecraft/world/entity/LivingEntity;F)F"))
    private float academy$sampleSwing(float vanilla, @Local(argsOnly = true) LivingEntity entity) {
        return EntityRenderContext.current(entity) instanceof ArmedEntityRenderState state
                ? state.swingAnimation : vanilla;
    }

    @ModifyExpressionValue(method = academy$render, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/WalkAnimationState;speed(F)F"))
    private float academy$sampleSpeed(float vanilla, @Local(argsOnly = true) LivingEntity entity) {
        return EntityRenderContext.current(entity) instanceof LivingEntityRenderState state
                ? state.walkAnimationSpeed : vanilla;
    }

    @ModifyExpressionValue(method = academy$render, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/WalkAnimationState;position(F)F"))
    private float academy$sampleWalk(float vanilla, @Local(argsOnly = true) LivingEntity entity) {
        return EntityRenderContext.current(entity) instanceof LivingEntityRenderState state
                ? state.walkAnimationPos : vanilla;
    }

    @ModifyExpressionValue(method = {academy$render, "setupRotations"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;getBedOrientation()Lnet/minecraft/core/Direction;"))
    private @Nullable Direction academy$bedOrientation(@Nullable Direction direction,
                                                       @Local(argsOnly = true) LivingEntity entity) {
        return EntityRenderContext.current(entity) instanceof LivingEntityRenderState state
                ? state.bedOrientation : direction;
    }

    @ModifyArg(method = academy$render, index = 3, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;setupRotations(Lnet/minecraft/world/entity/LivingEntity;Lcom/mojang/blaze3d/vertex/PoseStack;FFFF)V"))
    private float academy$sampleBodyRotation(float vanilla, @Local(argsOnly = true) LivingEntity entity) {
        return (!entity.isPassenger() || EntityRenderContext.isInventoryPreview(entity))
                && EntityRenderContext.current(entity) instanceof LivingEntityRenderState state
                ? state.bodyRot : vanilla;
    }

    @ModifyArg(method = academy$render, index = 4, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/model/EntityModel;setupAnim(Lnet/minecraft/world/entity/Entity;FFFFF)V"))
    private float academy$sampleYaw(float vanilla, @Local(argsOnly = true) LivingEntity entity) {
        var state = EntityRenderContext.current(entity);
        return state != null && (!entity.isPassenger() || EntityRenderContext.isInventoryPreview(entity)) ? state.yRot : vanilla;
    }

    @ModifyArg(method = academy$render, index = 5, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/model/EntityModel;setupAnim(Lnet/minecraft/world/entity/Entity;FFFFF)V"))
    private float academy$samplePitch(float vanilla, @Local(argsOnly = true) LivingEntity entity) {
        var state = EntityRenderContext.current(entity);
        return state != null ? state.xRot : vanilla;
    }

    @ModifyArg(method = academy$render, index = 2, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;getRenderType(Lnet/minecraft/world/entity/LivingEntity;ZZZ)Lnet/minecraft/client/renderer/RenderType;"))
    private boolean academy$quantumTransparency(boolean translucent, @Local(argsOnly = true) LivingEntity entity) {
        var state = EntityRenderContext.current(entity);
        var quantum = state == null ? null : state.getRenderData(QuantumInterferenceLayer.CONTEXT_KEY);
        return translucent || quantum != null && quantum.active();
    }

    @ModifyArg(method = academy$render, index = 4, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/model/EntityModel;renderToBuffer(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V"))
    private int academy$quantumTint(int tint, @Local(argsOnly = true) LivingEntity entity) {
        var state = EntityRenderContext.current(entity);
        if (state == null) return tint;
        var quantum = state.getRenderData(QuantumInterferenceLayer.CONTEXT_KEY);
        if (quantum == null || !quantum.active()) return tint;
        var alpha = Math.max(Mth.sin(state.ageInTicks * 0.125F), 0.0F);
        return ARGB32.color((int) (alpha * 255), 255, 255, 255);
    }
}
