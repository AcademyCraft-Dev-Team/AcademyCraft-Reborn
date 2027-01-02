package org.academy.addon.mixin.client;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import org.academy.addon.client.mentalout.PlayerControlClientState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LocalPlayer.class)
public abstract class MixinAddonLocalPlayer extends AbstractClientPlayer {
    protected MixinAddonLocalPlayer(ClientLevel level, GameProfile gameProfile) {
        super(level, gameProfile);
    }

    @Inject(
            method = "aiStep",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/neoforged/neoforge/client/ClientHooks;onMovementInputUpdate(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/client/player/ClientInput;)V",
                    shift = At.Shift.AFTER
            )
    )
    private void academy$applyAuthorizedPlayerControlInputBeforeActions(CallbackInfo ignoredCi) {
        var player = LocalPlayer.class.cast(this);
        PlayerControlClientState.applyAuthorizedInput(player);
        if (PlayerControlClientState.prepareAuthorizedFlight(player)) {
            this.jumpTriggerTime = 0;
        }
    }

    @Inject(method = "applyInput", at = @At("HEAD"))
    private void academy$applyAuthorizedPlayerControlInput(CallbackInfo ignoredCi) {
        PlayerControlClientState.applyAuthorizedInput(LocalPlayer.class.cast(this));
    }
}
