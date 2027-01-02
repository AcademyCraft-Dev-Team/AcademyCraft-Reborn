package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.world.entity.HumanoidArm;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.academy.api.client.render.state.AvatarRenderState;
import org.academy.api.client.render.state.CameraRenderState;
import org.academy.api.client.render.state.SubmitNodeCollector;
import org.academy.api.client.render.vfxgraph.shape.FirstPersonHandSurface;
import org.academy.api.client.render.vfxgraph.shape.HumanoidSurfacePose;
import org.academy.internal.client.animation.AbilityDeveloperSleepClient;
import org.academy.internal.client.animation.EntityRenderContext;
import org.academy.internal.client.animation.YsmAnimationClient;
import org.academy.internal.common.ability.electromaster.skills.lv5.ForcedEvolution;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerRenderer.class)
public abstract class MixinPlayerRenderer {
    @Unique
    private static final String academy$renderPlayer = "render(Lnet/minecraft/client/player/AbstractClientPlayer;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V";

    @Shadow
    protected abstract void setModelProperties(AbstractClientPlayer player);

    @Inject(method = academy$renderPlayer, at = @At("HEAD"), order = 900, cancellable = true)
    private void academy$offerPlayerModel(AbstractClientPlayer player, float yaw, float partialTick, PoseStack pose,
                                          MultiBufferSource buffers, int light, CallbackInfo ci,
                                          @Share("playerPre") LocalBooleanRef posted) {
        if (!YsmAnimationClient.combinedRenderers()) return;
        if (player.level().getEntity(player.getId()) != player) return;
        setModelProperties(player);
        var event = new RenderPlayerEvent.Pre(player, PlayerRenderer.class.cast(this), partialTick, pose, buffers, light);
        posted.set(true);
        NeoForge.EVENT_BUS.post(event);
        YsmAnimationClient.recordPlayerModel(player, event.isCanceled());
        if (event.isCanceled()) ci.cancel();
    }

    @WrapOperation(method = academy$renderPlayer, at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/neoforged/bus/api/IEventBus;post(Lnet/neoforged/bus/api/Event;)Lnet/neoforged/bus/api/Event;"))
    private Event academy$postPlayerPreOnce(IEventBus bus, Event event, Operation<Event> original,
                                             @Share("playerPre") LocalBooleanRef posted) {
        return posted.get() ? event : original.call(bus, event);
    }

    @Unique
    private static final String academy$rotations = "setupRotations(Lnet/minecraft/client/player/AbstractClientPlayer;Lcom/mojang/blaze3d/vertex/PoseStack;FFFF)V";

    @Inject(method = academy$rotations, at = @At("HEAD"))
    private void academy$alignWithPod(AbstractClientPlayer player, PoseStack pose, float ignoredAge, float ignoredBodyRot,
                                       float ignoredPartialTick, float ignoredScale, CallbackInfo ignoredCi) {
        if (EntityRenderContext.current(player) instanceof AvatarRenderState state) {
            AbilityDeveloperSleepClient.applyModelTransform(state, pose);
        }
    }

    @ModifyExpressionValue(method = academy$rotations, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/AbstractClientPlayer;getSwimAmount(F)F"))
    private float academy$swimAmount(float vanilla, @Local(argsOnly = true) AbstractClientPlayer player) {
        return EntityRenderContext.current(player) instanceof AvatarRenderState state ? state.swimAmount : vanilla;
    }

    @ModifyExpressionValue(method = academy$rotations, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/AbstractClientPlayer;getViewXRot(F)F"))
    private float academy$inventoryViewPitch(float vanilla, @Local(argsOnly = true) AbstractClientPlayer player) {
        return EntityRenderContext.isInventoryPreview(player) && EntityRenderContext.current(player) instanceof AvatarRenderState state
                ? state.xRot : vanilla;
    }

    @Inject(method = academy$rotations, at = @At("RETURN"))
    private void academy$captureRoot(AbstractClientPlayer player, PoseStack pose, float ignoredAge, float ignoredBodyRot,
                                      float ignoredPartialTick, float scale, CallbackInfo ignoredCi) {
        if (EntityRenderContext.isInventoryPreview(player)) return;
        var matrix = new Matrix4f(pose.last().pose());
        matrix.scale(-1.0f, -1.0f, 1.0f);
        matrix.scale(0.9375f);
        matrix.translate(0.0f, -1.501f, 0.0f);
        HumanoidSurfacePose.captureRoot(player.getId(), matrix);
    }

    @Inject(method = "renderHand", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/client/model/geom/ModelPart;render(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;II)V"),
            cancellable = true)
    private void academy$maskHand(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player,
                                  ModelPart arm, ModelPart sleeve, CallbackInfo ci) {
        boolean right = arm == PlayerRenderer.class.cast(this).getModel().rightArm;
        if (ForcedEvolution.Client.hand(pose, new SubmitNodeCollector(buffers), arm, right)) ci.cancel();
    }

    @Inject(method = "renderHand", at = @At("RETURN"))
    private void academy$captureFirstPersonArm(PoseStack pose, MultiBufferSource ignoredBuffers, int ignoredLight,
                                               AbstractClientPlayer player, ModelPart arm, ModelPart ignoredSleeve,
                                               CallbackInfo ignoredCi) {
        var model = PlayerRenderer.class.cast(this).getModel();
        var side = arm == model.rightArm ? HumanoidArm.RIGHT
                : arm == model.leftArm ? HumanoidArm.LEFT : null;
        if (side == null) return;
        pose.pushPose();
        try {
            arm.translateAndRotate(pose);
            var slim = player.getSkin().model() == PlayerSkin.Model.SLIM;
            var view = CameraRenderState.current().viewRotationMatrix;
            FirstPersonHandSurface.addArm(side, view.mul(pose.last().pose()), slim);
        } finally {
            pose.popPose();
        }
    }
}
