package org.academy.mixin.common;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.server.world.level.storage.UnavailablePlayerItems;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

@Mixin(PlayerList.class)
public abstract class MixinPlayerList {
    @Shadow
    public abstract MinecraftServer getServer();

    @Inject(method = "loadPlayerData", at = @At("RETURN"))
    private void academy$preserveUnavailableItems(CallbackInfoReturnable<Optional<CompoundTag>> result) {
        result.getReturnValue().ifPresent(UnavailablePlayerItems::reconcile);
    }

    @Inject(method = "placeNewPlayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;teleport(DDDFF)V"))
    private void onPlayerConnect(Connection ignoredConnection, ServerPlayer player, CommonListenerCookie ignoredCookie, CallbackInfo ignoredCi) {
        var context = getServer();
        context.getAcademyCraftServer().getAbilitySystemServer().onPlayerLogin(player);
    }

    @Inject(method = "remove", at = @At("HEAD"))
    private void onPlayerDisconnect(ServerPlayer player, CallbackInfo ignoredCi) {
        VectorReflection.Server.clearProtection(player);
        var context = getServer();
        context.getAcademyCraftServer().getAbilitySystemServer().onPlayerLogout(player);
    }
}
