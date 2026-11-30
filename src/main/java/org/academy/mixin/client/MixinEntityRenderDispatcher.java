package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import org.academy.internal.client.ability.mentalout.MentalIntrusionClientState;
import org.academy.internal.client.ability.teleport.ChunkLeapGodView;
import org.academy.internal.client.time.TemporalEntityPresentation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderDispatcher.class)
public abstract class MixinEntityRenderDispatcher {
    @WrapOperation(method = "extractEntity", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;createRenderState(Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;"))
    private EntityRenderState academy$sampleTemporalPose(EntityRenderer<?, ?> renderer, Entity entity,
            float partialTick, Operation<EntityRenderState> original) {
        var state = original.call(renderer, entity, TemporalEntityPresentation.samplePhase(entity, partialTick));
        TemporalEntityPresentation.sampleAcceleratedMotion(entity, state, partialTick);
        return state;
    }

    @Inject(method = "submit", at = @At("HEAD"))
    private void academy$captureSurfaceEntity(net.minecraft.client.renderer.entity.state.EntityRenderState state,
            net.minecraft.client.renderer.state.level.CameraRenderState camera, double x, double y, double z,
            com.mojang.blaze3d.vertex.PoseStack pose, net.minecraft.client.renderer.SubmitNodeCollector collector,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        org.academy.api.client.render.post.WorldSurfaceMasks.capture(state, camera, x, y, z, pose);
    }
    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
    private <E extends Entity> void academy$hideMentalPerceptionTarget(
            E entity,
            Frustum culler,
            double camX,
            double camY,
            double camZ,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (MentalIntrusionClientState.isHidden(entity)) cir.setReturnValue(false);
        if (org.academy.internal.client.render.entitycut.EntityCutClient.hides(entity)) cir.setReturnValue(false);
        // God view looks down from outside the world; drawing the player from there is an obstruction.
        if (ChunkLeapGodView.isActive() && entity == net.minecraft.client.Minecraft.getInstance().player) {
            cir.setReturnValue(false);
        }
    }
}
