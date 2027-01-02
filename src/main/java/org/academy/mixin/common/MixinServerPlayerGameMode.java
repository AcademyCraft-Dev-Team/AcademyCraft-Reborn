package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import org.academy.internal.common.attribute.BlockLootPlayerContext;
import org.academy.internal.common.sublevel.SubLevelInteractionSpace;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayerGameMode.class)
public abstract class MixinServerPlayerGameMode {
    @Shadow
    protected ServerPlayer player;

    @ModifyExpressionValue(method = {"destroyBlock", "removeBlock"}, at = @At(value = "FIELD",
            target = "Lnet/minecraft/server/level/ServerPlayerGameMode;level:Lnet/minecraft/server/level/ServerLevel;"))
    private ServerLevel academy$plotLevel(ServerLevel original) {
        return (ServerLevel) SubLevelInteractionSpace.levelFor(player, original);
    }

    @Inject(method = "destroyBlock", at = @At("HEAD"))
    private void academy$pushBlockLootPlayer(BlockPos ignoredPos, CallbackInfoReturnable<Boolean> ignoredCir) {
        BlockLootPlayerContext.push(player);
    }

    @Inject(method = "destroyBlock", at = @At("RETURN"))
    private void academy$popBlockLootPlayer(BlockPos ignoredPos, CallbackInfoReturnable<Boolean> ignoredCir) {
        BlockLootPlayerContext.pop();
    }
}
