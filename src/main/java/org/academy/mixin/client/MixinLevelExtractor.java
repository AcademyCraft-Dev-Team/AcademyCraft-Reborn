package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import org.academy.internal.client.ability.mentalout.MentalIntrusionClientState;
import org.academy.internal.client.renderer.entity.layers.CloudroomLayer;
import org.academy.internal.client.time.TemporalClientRuntime;
import org.academy.internal.common.ability.accelerator.flight.WingFlightPose;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelExtractor.class)
public abstract class MixinLevelExtractor {
    @WrapMethod(method = "extractVisibleEntities")
    private void academy$extractWorldEntities(Camera camera, Frustum frustum, DeltaTracker delta,
                                               LevelRenderState state, Operation<Void> original) {
        TemporalClientRuntime.extractWorldEntities(() -> original.call(camera, frustum, delta, state));
    }

    @WrapOperation(method = "extractVisibleEntities", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/extract/LevelExtractor;extractEntity(Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;"))
    private EntityRenderState academy$restoreCloudroomModel(LevelExtractor extractor, Entity entity, float partialTick,
                                                          Operation<EntityRenderState> original) {
        var state = original.call(extractor, entity, partialTick);
        // EntityCulling substitutes an interaction marker after the visibility check.
        if (state.entityType == EntityTypes.INTERACTION && entity instanceof LivingEntity living
                && CloudroomLayer.shouldReveal(living)) {
            return Minecraft.getInstance().getEntityRenderDispatcher().extractEntity(entity, partialTick);
        }
        return state;
    }

    @Inject(method = "isEntityVisible", at = @At("HEAD"), cancellable = true)
    private void academy$keepWingFlyerVisibleWhileChunksCompile(
            Entity entity,
            Frustum frustum,
            double ignoredCamX,
            double ignoredCamY,
            double ignoredCamZ,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (MentalIntrusionClientState.isHidden(entity)) {
            cir.setReturnValue(false);
            return;
        }
        if (entity instanceof LivingEntity living
                && CloudroomLayer.shouldReveal(living)
                && frustum.isVisible(entity.getBoundingBox())) {
            cir.setReturnValue(true);
            return;
        }
        // Vanilla additionally requires the entity's chunk section to be compiled and
        // visible. A fast player can outrun that compilation and blink every other frame.
        if (entity instanceof Avatar avatar && WingFlightPose.hasActiveFlightPose(avatar)) {
            cir.setReturnValue(true);
        }
    }
}
