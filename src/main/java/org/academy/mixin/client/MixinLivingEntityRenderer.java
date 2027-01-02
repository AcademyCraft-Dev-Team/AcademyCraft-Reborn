package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.PlayerItemInHandLayer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import org.academy.internal.client.ability.mentalout.MentaloutRosterClientState;
import org.academy.internal.client.ability.mentalout.WideAreaInterferenceClientState;
import org.academy.internal.client.renderer.entity.layers.quantum.QuantumInterferenceLayer;
import org.academy.internal.common.ability.electromaster.skills.lv5.ForcedEvolution;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntityRenderer.class)
public abstract class MixinLivingEntityRenderer<S extends LivingEntityRenderState> {
    private static final int MENTALOUT_OUTLINE_COLOR = 0xFFFF7A18;

    @Inject(method = "getRenderType", at = @At("HEAD"), cancellable = true)
    private void academy$maskAvatar(S state, boolean visible, boolean transparent, boolean glowing,
                                    CallbackInfoReturnable<RenderType> cir) {
        if (ForcedEvolution.Client.masked(state)) cir.setReturnValue(null);
    }

    @Inject(method = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/model/EntityModel;setupAnim(Ljava/lang/Object;)V",
                    shift = At.Shift.AFTER))
    private void academy$submitMask(S state, PoseStack stack, SubmitNodeCollector collector,
                                    CameraRenderState camera, CallbackInfo ci) {
        if (state instanceof AvatarRenderState avatar) ForcedEvolution.Client.submitMask(avatar, stack, collector);
    }

    @WrapWithCondition(method = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/layers/RenderLayer;submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/EntityRenderState;FF)V"))
    private boolean academy$filterMaskLayer(RenderLayer<?, ?> layer, PoseStack stack, SubmitNodeCollector collector,
                                            int light, EntityRenderState state, float yaw, float pitch) {
        return !(state instanceof AvatarRenderState avatar) || !ForcedEvolution.Client.masked(avatar)
                || layer instanceof PlayerItemInHandLayer;
    }

    @ModifyVariable(
            method = "getRenderType",
            at = @At("HEAD"),
            argsOnly = true,
            name = "forceTransparent")
    private boolean getRenderType(boolean forceTransparent, @Local(argsOnly = true, name = "state") S state) {
        var quantum = state.getRenderData(QuantumInterferenceLayer.CONTEXT_KEY);
        return forceTransparent || (quantum != null && quantum.active());
    }

    @Inject(method = "getModelTint", at = @At("HEAD"), cancellable = true)
    private void getModelTint(S state, CallbackInfoReturnable<Integer> cir) {
        var quantum = state.getRenderData(QuantumInterferenceLayer.CONTEXT_KEY);
        if (quantum == null || !quantum.active()) return;
        cir.setReturnValue(ARGB.color(
                (int) (Math.max(Mth.sin(state.ageInTicks * 0.125), 0) * 255), 255, 255, 255
        ));
    }

    @Inject(method = "extractRenderState", at = @At("RETURN"))
    private void academy$highlightMentaloutTarget(
            LivingEntity entity,
            S state,
            float ignoredPartialTick,
            CallbackInfo ignoredCi
    ) {
        if (WideAreaInterferenceClientState.shouldOutline(entity)) {
            state.outlineColor = WideAreaInterferenceClientState.outlineColor(entity);
        } else if (MentaloutRosterClientState.isControlledTarget(entity.getUUID())) {
            state.outlineColor = MENTALOUT_OUTLINE_COLOR;
        }
    }
}
