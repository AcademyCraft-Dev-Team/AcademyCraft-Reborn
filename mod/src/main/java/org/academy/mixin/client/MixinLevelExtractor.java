package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.academy.internal.client.renderer.entity.layers.CloudroomLayer;
import org.academy.internal.common.ability.accelerator.flight.WingFlightPose;
import org.academy.internal.common.world.entity.structure.NativeStructureProjectionEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelRenderer.class)
public abstract class MixinLevelExtractor {
    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;shouldRender(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/culling/Frustum;DDD)Z"))
    private boolean academy$keepWingFlyerVisible(EntityRenderDispatcher renderer, Entity entity, Frustum frustum,
                                                 double x, double y, double z, Operation<Boolean> original) {
        return academy$alwaysVisible(entity, frustum) || original.call(renderer, entity, frustum, x, y, z);
    }

    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;isSectionCompiled(Lnet/minecraft/core/BlockPos;)Z"))
    private boolean academy$visibleDuringCompilation(LevelRenderer renderer, BlockPos position,
                                                     Operation<Boolean> original, @Local Entity entity, @Local Frustum frustum) {
        return entity instanceof NativeStructureProjectionEntity || original.call(renderer, position)
                || academy$alwaysVisible(entity, frustum);
    }

    @Unique
    private static boolean academy$alwaysVisible(Entity entity, Frustum frustum) {
        return entity instanceof LivingEntity living && CloudroomLayer.shouldReveal(living)
                && frustum.isVisible(entity.getBoundingBox())
                || entity instanceof Player avatar && WingFlightPose.hasActiveFlightPose(avatar);
    }
}
