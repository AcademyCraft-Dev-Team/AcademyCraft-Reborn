package org.academy.mixin.client;

import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.academy.internal.client.renderer.entity.layers.CloudroomLayer;
import org.academy.internal.common.ability.accelerator.flight.WingFlightPose;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelExtractor.class)
public abstract class MixinLevelExtractor {
    @Inject(method = "isEntityVisible", at = @At("HEAD"), cancellable = true)
    private void academy$keepWingFlyerVisibleWhileChunksCompile(
            Entity entity,
            Frustum frustum,
            double ignoredCamX,
            double ignoredCamY,
            double ignoredCamZ,
            float ignoredPartialTicks,
            long ignoredChunkFadeDuration,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (entity instanceof LivingEntity living
                && CloudroomLayer.shouldReveal(living)
                && frustum.isVisible(entity.getBoundingBox())) {
            cir.setReturnValue(true);
            return;
        }

        if (entity instanceof Avatar avatar && WingFlightPose.hasActiveFlightPose(avatar)) {
            cir.setReturnValue(true);
        }
    }
}
