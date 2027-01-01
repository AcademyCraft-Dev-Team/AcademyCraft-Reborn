package org.academy.mixin.common;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.academy.internal.common.world.level.block.ImaginaryDistrictPhase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.BiConsumer;

@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class MixinImaginaryDistrictBlockState {
    @Inject(method = "onExplosionHit", at = @At("HEAD"), cancellable = true)
    private void academy$protectExplosionHit(ServerLevel level, BlockPos pos, Explosion ignoredExplosion,
                                             BiConsumer<ItemStack, BlockPos> ignoredDrops, CallbackInfo ci) {
        if (ImaginaryDistrictPhase.blocksExplosion(level, pos, BlockState.class.cast(this))) ci.cancel();
    }

    @Inject(method = "getDestroySpeed", at = @At("HEAD"), cancellable = true)
    private void academy$protectedHardness(BlockGetter level, BlockPos pos, CallbackInfoReturnable<Float> result) {
        if (ImaginaryDistrictPhase.isProtected(level, pos)) result.setReturnValue(-1.0F);
    }

    @Inject(method = {
            "getCollisionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
            "getShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;"
    }, at = @At("HEAD"), cancellable = true)
    private void academy$templateShape(BlockGetter level, BlockPos pos, CollisionContext context,
                                       CallbackInfoReturnable<VoxelShape> result) {
        if (context instanceof EntityCollisionContext actor && actor.getEntity() != null
                && !ImaginaryDistrictPhase.canPerceive(actor.getEntity())
                && ImaginaryDistrictPhase.isTemplateBlock(level, pos)) result.setReturnValue(Shapes.empty());
    }
}
