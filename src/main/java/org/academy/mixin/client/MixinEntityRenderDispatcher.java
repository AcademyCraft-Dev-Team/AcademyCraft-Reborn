package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.context.ContextKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.academy.AcademyCraft;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.academy.api.client.render.AvatarBackPose;
import org.academy.api.client.render.post.WorldSurfaceMasks;
import org.academy.api.common.geometry.EntityMaterialProfiles;
import org.academy.internal.client.ability.mentalout.MentalIntrusionClientState;
import org.academy.internal.client.ability.teleport.ChunkLeapGodView;
import org.academy.internal.client.animation.GeckoPlayerModelAdapter;
import org.academy.internal.client.render.vfx.WorldLineOverlayPass;
import org.academy.internal.client.render.entitycut.EntityCutClient;
import org.academy.internal.client.render.entitycut.VanillaEntitySnapshot;
import org.academy.internal.client.time.ProtectedView;
import org.academy.internal.client.time.TemporalClientRuntime;
import org.academy.internal.client.time.TemporalEntityPresentation;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.erosion.LivingErosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderDispatcher.class)
public abstract class MixinEntityRenderDispatcher {
    @Unique
    private static final ContextKey<VanillaEntitySnapshot.Damage> academy$wounds =
            new ContextKey<>(AcademyCraft.academy("material_surface"));
    @WrapOperation(method = "extractEntity", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;createRenderState(Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;"))
    private EntityRenderState academy$sampleTemporalPose(EntityRenderer<?, ?> renderer, Entity entity,
            float partialTick, Operation<EntityRenderState> original) {
        if (!TemporalClientRuntime.extractingWorldEntities()) {
            return academy$bindMaterial(entity, original.call(renderer, entity, partialTick), partialTick);
        }
        if (TemporalClientRuntime.protectsLocalRender(entity)) return academy$renderLocal(renderer, entity);
        var state = original.call(renderer, entity, TemporalEntityPresentation.samplePhase(entity, partialTick));
        return academy$finishPose(entity, state, partialTick);
    }

    @Unique
    @SuppressWarnings("unchecked")
    private static EntityRenderState academy$renderLocal(EntityRenderer<?, ?> renderer, Entity entity) {
        var player = (LocalPlayer) entity;
        float frame = ProtectedView.playerFrame(player);
        float phase = TemporalEntityPresentation.samplePhase(player, frame);
        var state = ((EntityRenderer<Entity, ?>) renderer).createRenderState(player, phase);
        if (state instanceof LivingEntityRenderState living) ProtectedView.restore(player, living, phase);
        return academy$finishPose(player, state, frame);
    }

    @Unique
    private static EntityRenderState academy$finishPose(Entity entity, EntityRenderState state, float partialTick) {
        TemporalEntityPresentation.applyRenderState(entity, state, partialTick);
        return academy$bindMaterial(entity, state, partialTick);
    }

    @Unique
    private static EntityRenderState academy$bindMaterial(Entity entity, EntityRenderState state, float partialTick) {
        if (entity instanceof LivingEntity living) {
            var grid = entity.getExistingDataOrNull(AttachmentTypes.LIVING_EROSION.get());
            state.setRenderData(academy$wounds, grid == null ? null : new VanillaEntitySnapshot.Damage(
                    LivingErosion.Frame.of(living, partialTick), grid,
                    EntityMaterialProfiles.original(living),entity.getId(),partialTick));
        }
        return state;
    }

    @WrapOperation(method = "submit", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;submit(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V"))
    private void academy$submitMaterial(EntityRenderer<?,?> renderer, EntityRenderState state,
            PoseStack pose, SubmitNodeCollector output,
            CameraRenderState camera, Operation<Void> original) {
        var damage = state.getRenderData(academy$wounds);
        if (damage != null && !state.isInvisible && VanillaEntitySnapshot.submitDamaged(
                damage, state, pose, output, collector -> original.call(renderer,state,new PoseStack(),collector,camera))) return;
        original.call(renderer,state,pose,output,camera);
    }
    @Inject(method = "submit", at = @At("HEAD"))
    private void academy$captureSurfaceEntity(EntityRenderState state,
            CameraRenderState camera, double x, double y, double z,
            PoseStack pose, SubmitNodeCollector ignoredCollector,
            CallbackInfo ignoredCi) {
        WorldSurfaceMasks.capture(state, camera, x, y, z, pose);
        if (state instanceof AvatarRenderState avatar && WorldLineOverlayPass.collectingEntities()) {
            AvatarBackPose.capture(avatar, pose, x, y, z, GeckoPlayerModelAdapter::backPose);
        }
    }
    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
    private <E extends Entity> void academy$hideMentalPerceptionTarget(
            E entity,
            Frustum ignoredCuller,
            double ignoredCamX,
            double ignoredCamY,
            double ignoredCamZ,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (MentalIntrusionClientState.isHidden(entity)) cir.setReturnValue(false);
        if (EntityCutClient.hides(entity)) cir.setReturnValue(false);
        // God view looks down from outside the world; drawing the player from there is an obstruction.
        if (ChunkLeapGodView.isActive() && entity == Minecraft.getInstance().player) {
            cir.setReturnValue(false);
        }
    }
}
