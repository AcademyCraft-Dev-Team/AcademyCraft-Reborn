package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.Entity;
import org.academy.api.client.render.post.WorldSurfaceMasks;
import org.academy.internal.client.ability.teleport.ChunkLeapGodView;
import org.academy.internal.client.time.ProtectedView;
import org.academy.internal.client.time.TemporalClientRuntime;
import org.academy.internal.client.time.TemporalEntityPresentation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderDispatcher.class)
public abstract class MixinEntityRenderDispatcher {
    @org.spongepowered.asm.mixin.Unique
    private static final net.minecraft.util.context.ContextKey<org.academy.internal.client.render.entitycut.VanillaEntitySnapshot.Damage> academy$wounds =
            new net.minecraft.util.context.ContextKey<>(org.academy.AcademyCraft.academy("material_surface"));
    @WrapOperation(method = "extractEntity", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;createRenderState(Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;"))
    private EntityRenderState academy$sampleTemporalPose(EntityRenderer<?, ?> renderer, Entity entity,
            float partialTick, Operation<EntityRenderState> original) {
        if (TemporalClientRuntime.protectsLocalRender(entity)) return academy$renderLocal(renderer, entity);
        var state = original.call(renderer, entity, TemporalEntityPresentation.samplePhase(entity, partialTick));
        return academy$finishPose(entity, state, partialTick);
    }

    @org.spongepowered.asm.mixin.Unique
    @SuppressWarnings("unchecked")
    private static EntityRenderState academy$renderLocal(EntityRenderer<?, ?> renderer, Entity entity) {
        var player = (net.minecraft.client.player.LocalPlayer) entity;
        float frame = ProtectedView.playerFrame(player);
        float phase = TemporalEntityPresentation.samplePhase(player, frame);
        var state = ((EntityRenderer<Entity, ?>) renderer).createRenderState(player, phase);
        if (state instanceof LivingEntityRenderState living) ProtectedView.restore(player, living, phase);
        return academy$finishPose(player, state, frame);
    }

    @org.spongepowered.asm.mixin.Unique
    private static EntityRenderState academy$finishPose(Entity entity, EntityRenderState state, float partialTick) {
        TemporalEntityPresentation.applyRenderState(entity, state, partialTick);
        if (entity instanceof net.minecraft.world.entity.LivingEntity living) {
            var grid = entity.getExistingDataOrNull(org.academy.internal.common.attachment.AttachmentTypes.LIVING_EROSION.get());
            state.setRenderData(academy$wounds, grid == null ? null : new org.academy.internal.client.render.entitycut.VanillaEntitySnapshot.Damage(
                    org.academy.internal.common.erosion.LivingErosion.Frame.of(living, partialTick), grid,
                    org.academy.api.common.geometry.EntityMaterialProfiles.original(living),entity.getId(),partialTick));
        }
        return state;
    }

    @WrapOperation(method = "submit", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;submit(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V"))
    private void academy$submitMaterial(EntityRenderer<?,?> renderer, EntityRenderState state,
            com.mojang.blaze3d.vertex.PoseStack pose, net.minecraft.client.renderer.SubmitNodeCollector output,
            net.minecraft.client.renderer.state.level.CameraRenderState camera, Operation<Void> original) {
        var damage = state.getRenderData(academy$wounds);
        if (damage != null && !state.isInvisible && org.academy.internal.client.render.entitycut.VanillaEntitySnapshot.submitDamaged(
                damage, pose, output, collector -> original.call(renderer,state,new com.mojang.blaze3d.vertex.PoseStack(),collector,camera))) return;
        original.call(renderer,state,pose,output,camera);
    }

    @Inject(method = "submit", at = @At("HEAD"))
    private void academy$captureSurfaceEntity(EntityRenderState state,
                                              CameraRenderState camera, double x, double y, double z,
                                              PoseStack pose, SubmitNodeCollector collector,
                                              CallbackInfo ci) {
        WorldSurfaceMasks.capture(state, camera, x, y, z, pose);
    }

    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
    private <E extends Entity> void academy$hideGodViewPlayer(
            E entity,
            Frustum culler,
            double camX,
            double camY,
            double camZ,
            float partialTick,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (org.academy.internal.client.render.entitycut.EntityCutClient.hides(entity)
                || ChunkLeapGodView.isActive() && entity == Minecraft.getInstance().player) {
            cir.setReturnValue(false);
        }
    }
}
