package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.academy.api.server.ability.accelerator.VectorBlockThrow;
import org.academy.internal.common.ability.teleport.program.TeleportPlacement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BlockItem.class)
public abstract class MixinBlockItemVectorDelivery {
    @ModifyExpressionValue(method = "useOn", at = @At(value = "NEW", target = "net/minecraft/world/item/context/BlockPlaceContext"))
    private BlockPlaceContext academy$keepDeliveryContext(BlockPlaceContext vanilla, UseOnContext use) {
        return use instanceof VectorBlockThrow.DeliveryPlacement delivery ? delivery : vanilla;
    }

    @WrapOperation(method = "canPlace", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;isUnobstructed(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Z"))
    private boolean academy$allowOccupiedLanding(Level level, BlockState state, BlockPos pos, CollisionContext collision,
                                                 Operation<Boolean> original, BlockPlaceContext placement, BlockState ignoredPlaced) {
        return placement instanceof VectorBlockThrow.DeliveryPlacement || placement instanceof TeleportPlacement
                || original.call(level, state, pos, collision);
    }
}
