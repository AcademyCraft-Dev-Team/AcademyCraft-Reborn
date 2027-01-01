package org.academy.mixin.common;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.academy.AcademyCraft;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.common.world.entity.misaka.protection.MisakaLifecycleGuard;
import org.academy.internal.server.misaka.MisakaTrackingProtocol;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerEntity.class)
public abstract class MixinMisakaServerPairing {
    @Shadow
    @Final
    private Entity entity;

    @Inject(method = "removePairing", at = @At("HEAD"), cancellable = true)
    private void academy$protectPairing(ServerPlayer player, CallbackInfo ci) {
        if (entity instanceof MisakaSisterEntity && !MisakaLifecycleGuard.mayStopTracking(ServerEntity.class.cast(this), entity, player))
            ci.cancel();
    }

    @Inject(method = "addPairing", at = @At("HEAD"), cancellable = true)
    private void academy$protectPairingStart(ServerPlayer player, CallbackInfo ci) {
        if (entity instanceof MisakaSisterEntity) {
            boolean allowed = MisakaLifecycleGuard.mayStartTracking(ServerEntity.class.cast(this), entity, player);
            if (Boolean.getBoolean("academy.misakaProtectionSmoke")) AcademyCraft.LOGGER.info(
                    "[Misaka lifecycle] server pairing id={} allowed={}", entity.getId(), allowed);
            if (!allowed) ci.cancel();
        }
    }

    @ModifyArg(method = "addPairing", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;send(Lnet/minecraft/network/protocol/Packet;)V"), index = 0)
    private Packet<?> academy$announcePairing(Packet<?> packet, @Local(argsOnly = true) ServerPlayer player) {
        return MisakaTrackingProtocol.start(ServerEntity.class.cast(this), entity, player, packet);
    }

    @ModifyArg(method = "removePairing", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;send(Lnet/minecraft/network/protocol/Packet;)V"), index = 0)
    private Packet<?> academy$authorizeUnpairing(Packet<?> packet, @Local(argsOnly = true) ServerPlayer player) {
        return MisakaTrackingProtocol.stop(ServerEntity.class.cast(this), entity, player, packet);
    }
}
