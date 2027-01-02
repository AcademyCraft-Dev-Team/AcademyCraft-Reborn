package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.academy.internal.common.sublevel.SubLevelInteractionSpace;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(PlayerInteractEvent.class)
abstract class MixinSubLevelPlayerInteractEvent {
    @ModifyReturnValue(method = "getLevel", at = @At("RETURN"))
    private Level academy$blockLevel(Level original) {
        var event = PlayerInteractEvent.class.cast(this);
        return event instanceof PlayerInteractEvent.RightClickBlock || event instanceof PlayerInteractEvent.LeftClickBlock
                ? SubLevelInteractionSpace.levelFor(event.getEntity(), original) : original;
    }
}
