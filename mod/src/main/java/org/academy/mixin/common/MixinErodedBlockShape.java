package org.academy.mixin.common;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.academy.internal.common.erosion.ErodedBlocks;
import org.academy.internal.common.erosion.ProjectileClearance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class MixinErodedBlockShape {
    @Inject(method = "getCollisionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
            at = @At("RETURN"), cancellable = true)
    private void academy$cachedCollision(BlockGetter level, BlockPos pos, CallbackInfoReturnable<VoxelShape> result) {
        var cell = ErodedBlocks.at(level, pos);
        if (cell != null && cell.state() == (Object) this) result.setReturnValue(cell.solid().shape());
    }

    @Inject(method = {
            "getCollisionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
            "getVisualShape",
            "getShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;"
    }, at = @At("RETURN"), cancellable = true)
    private void academy$remainingMaterial(BlockGetter level, BlockPos pos, CollisionContext context,
                                           CallbackInfoReturnable<VoxelShape> result) {
        if (result.getReturnValue().isEmpty()) return;
        var cell = ErodedBlocks.at(level, pos);
        if (cell == null || cell.state() != (Object) this) return;
        if (context instanceof EntityCollisionContext actor
                && actor.getEntity() instanceof Projectile projectile) {
            double radius = ProjectileClearance.radius(projectile);
            result.setReturnValue(cell.solid().sweptBlockShape(new Vec3(radius, radius, radius)));
        } else result.setReturnValue(cell.solid().shape());
    }

    @Inject(method = "isViewBlocking", at = @At("RETURN"), cancellable = true)
    private void academy$perforatedView(BlockGetter level, BlockPos pos, AABB ignoredBounds, CallbackInfoReturnable<Boolean> result) {
        if (!result.getReturnValueZ()) return;
        var cell = ErodedBlocks.at(level, pos);
        if (cell != null && cell.state() == (Object) this) result.setReturnValue(false);
    }

    @Inject(method = "isSuffocating", at = @At("RETURN"), cancellable = true)
    private void academy$perforatedVolume(BlockGetter level, BlockPos pos, CallbackInfoReturnable<Boolean> result) {
        if (!result.getReturnValueZ()) return;
        var cell = ErodedBlocks.at(level, pos);
        if (cell != null && cell.state() == (Object) this) result.setReturnValue(false);
    }
}
