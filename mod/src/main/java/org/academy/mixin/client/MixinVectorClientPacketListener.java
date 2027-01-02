package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ClientboundPlayerCombatKillPacket;
import net.minecraft.world.entity.LivingEntity;
import org.academy.internal.common.ability.accelerator.reflection.VectorHealthLedger;
import org.academy.internal.common.ability.accelerator.reflection.VectorHealthSnapshot;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.ref.WeakReference;

@Mixin(ClientPacketListener.class)
public abstract class MixinVectorClientPacketListener implements VectorHealthSnapshot.Session {
    @Unique
    private VectorHealthSnapshot academy$lastVectorSnapshot = VectorHealthSnapshot.EMPTY;
    @Unique
    private WeakReference<@Nullable LivingEntity> academy$vectorOwner = new WeakReference<>(null);

    @Override
    public VectorHealthSnapshot academy$vectorSnapshot(LivingEntity player) {
        var minecraft = Minecraft.getInstance();
        return academy$vectorOwner.get() == player && minecraft.player == player && minecraft.getConnection() == (Object) this
                ? academy$lastVectorSnapshot : VectorHealthSnapshot.EMPTY;
    }

    @Override
    public boolean academy$advanceVectorSnapshot(LivingEntity player, VectorHealthSnapshot snapshot) {
        if (Minecraft.getInstance().player != player || Minecraft.getInstance().getConnection() != (Object) this
                || !snapshot.newerThan(academy$lastVectorSnapshot, academy$vectorOwner.get() == player)) return false;
        academy$lastVectorSnapshot = snapshot;
        academy$vectorOwner = new WeakReference<>(player);
        return true;
    }

    @WrapOperation(method = "handleSetHealth", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;hurtTo(F)V"))
    private void academy$receivePlayerHealth(LocalPlayer player, float health, Operation<Void> original) {
        VectorHealthLedger.applyServerHealth(player, health, () -> original.call(player, health));
    }

    @Inject(method = "handlePlayerCombatKill", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;shouldShowDeathScreen()Z"), cancellable = true)
    private void academy$checkDeathNotification(ClientboundPlayerCombatKillPacket packet, CallbackInfo ci) {
        var player = Minecraft.getInstance().player;
        if (player != null && player.connection == (Object) this && packet.playerId() == player.getId()
                && VectorHealthSnapshot.current(player).active()) ci.cancel();
    }
}
