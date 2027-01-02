package org.academy.addon.mixin.common;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.academy.addon.common.world.level.block.entity.RealShapingOrigins;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(FallingBlockEntity.class)
abstract class MixinRealShapingFallingBlock {
    @Unique
    private static final String academy$originKey = "academy:real_shaping_origin";

    @WrapMethod(method = "fall")
    private static FallingBlockEntity academy$startFall(Level level, BlockPos pos, BlockState state, Operation<FallingBlockEntity> original) {
        var origin = level instanceof ServerLevel ? RealShapingOrigins.get(level, pos) : null;
        var entity = original.call(level, pos, state);
        if (origin != null)
            entity.getPersistentData().store(academy$originKey, RealShapingOrigins.Origin.CODEC, origin);
        return entity;
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean academy$land(Level level, BlockPos pos, BlockState state, Operation<Boolean> original) {
        boolean placed = original.call(level, pos, state);
        if (placed && level instanceof ServerLevel server) {
            var entity = FallingBlockEntity.class.cast(this);
            entity.getPersistentData().read(academy$originKey, RealShapingOrigins.Origin.CODEC)
                    .ifPresent(origin -> RealShapingOrigins.landed(server, pos, origin));
        }
        return placed;
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/item/FallingBlockEntity;spawnAtLocation(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/ItemLike;)Lnet/minecraft/world/entity/item/ItemEntity;"))
    private @Nullable ItemEntity academy$drop(FallingBlockEntity entity, ServerLevel level, ItemLike item, Operation<ItemEntity> original) {
        var origin = entity.getPersistentData().read(academy$originKey, RealShapingOrigins.Origin.CODEC);
        if (origin.isEmpty()) return original.call(entity, level, item);
        return origin.get().refunded() ? null : entity.spawnAtLocation(level, RealShapingOrigins.body(origin.get()));
    }
}
