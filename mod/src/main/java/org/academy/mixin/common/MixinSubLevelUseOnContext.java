package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import org.academy.internal.common.sublevel.SubLevelInteractionSpace;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(UseOnContext.class)
abstract class MixinSubLevelUseOnContext {
    @ModifyExpressionValue(method = "<init>(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/phys/BlockHitResult;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;level()Lnet/minecraft/world/level/Level;"))
    private static Level academy$interactionLevel(Level original, Player player) {
        return SubLevelInteractionSpace.levelFor(player, original);
    }

    @ModifyReturnValue(method = "getHorizontalDirection", at = @At("RETURN"))
    private Direction academy$horizontal(Direction original) {
        var context = UseOnContext.class.cast(this);
        var space = SubLevelInteractionSpace.current();
        return space != null && space.owns(context.getLevel()) && context.getPlayer() != null
                ? Direction.fromYRot(context.getRotation()) : original;
    }

    @ModifyReturnValue(method = "getRotation", at = @At("RETURN"))
    private float academy$rotation(float original) {
        var actor = UseOnContext.class.cast(this).getPlayer();
        return actor == null ? original : SubLevelInteractionSpace.yaw(actor, original);
    }
}
