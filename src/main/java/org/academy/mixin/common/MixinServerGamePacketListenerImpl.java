package org.academy.mixin.common;

import net.minecraft.network.protocol.game.*;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.entity.Relative;
import org.academy.api.common.damage.AbilityHitEffects;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.common.ability.accelerator.flight.WingFlightPose;
import org.academy.internal.common.ability.mentalout.control.PlayerControlSessionManager;
import org.academy.internal.common.ability.mentalout.control.MentalControlRuntime;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.common.ability.electromaster.skills.lv3.MagnetManipulation;
import org.academy.internal.server.time.TemporalRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class MixinServerGamePacketListenerImpl {
    @Shadow
    private boolean clientIsFloating;

    @Inject(method = "teleport(Lnet/minecraft/world/entity/PositionMoveRotation;Ljava/util/Set;)V", at = @At("HEAD"), cancellable = true)
    private void academy$guardSpatialTeleport(PositionMoveRotation change, Set<Relative> relatives, CallbackInfo ci) {
        var player = ServerGamePacketListenerImpl.class.cast(this).player;
        var destination = PositionMoveRotation.calculateAbsolute(PositionMoveRotation.of(player), change, relatives).position();
        if (EntityMotionGuard.shouldBlockSpatialTeleport(player, destination)) ci.cancel();
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void academy$allowActiveMagneticHover(CallbackInfo ignoredCi) {
        var player = ServerGamePacketListenerImpl.class.cast(this).player;
        if (MagnetManipulation.Server.isControllingSelfMovement(player)
                || WingFlightPose.hasActiveWing(player)) clientIsFloating = false;
    }

    private static final String ENSURE_MAIN_THREAD =
            "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V";

    @Inject(
            method = "handleMovePlayer",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V",
                    shift = At.Shift.AFTER
            ),
            cancellable = true
    )
    private void academy$rejectImprisonedPlayerMovement(
            ServerboundMovePlayerPacket packet,
            CallbackInfo ci
    ) {
        var listener = ServerGamePacketListenerImpl.class.cast(this);
        var player = listener.player;
        if (AbilityHitEffects.electricalInterruptionTicks(player) > 0) {
            player.connection.teleport(player.getX(), player.getY(), player.getZ(),
                    packet.getYRot(player.getYRot()), packet.getXRot(player.getXRot()));
            ci.cancel();
            return;
        }
        if (PlayerControlSessionManager.validateMovePlayer(player, packet)) {
            ci.cancel();
            return;
        }
        if (EntityMotionGuard.correctImprisonedPlayer(
                player,
                packet.getYRot(player.getYRot()),
                packet.getXRot(player.getXRot())
        )) {
            ci.cancel();
        }
    }

    @Inject(method = "handleInteract", at = @At(value = "INVOKE", target = ENSURE_MAIN_THREAD,
            shift = At.Shift.AFTER), cancellable = true)
    private void academy$blockControlledInteract(ServerboundInteractPacket ignoredPacket, CallbackInfo ci) {
        if (academy$blocksUntrustedAction()) ci.cancel();
    }

    @Inject(method = "handlePlayerAction", at = @At(value = "INVOKE", target = ENSURE_MAIN_THREAD,
            shift = At.Shift.AFTER), cancellable = true)
    private void academy$blockControlledPlayerAction(ServerboundPlayerActionPacket ignoredPacket, CallbackInfo ci) {
        if (academy$blocksUntrustedAction()) ci.cancel();
    }

    @Inject(method = "handleUseItemOn", at = @At(value = "INVOKE", target = ENSURE_MAIN_THREAD,
            shift = At.Shift.AFTER), cancellable = true)
    private void academy$blockControlledUseItemOn(ServerboundUseItemOnPacket ignoredPacket, CallbackInfo ci) {
        if (academy$blocksUntrustedAction()) ci.cancel();
    }

    @Inject(method = "handleUseItem", at = @At(value = "INVOKE", target = ENSURE_MAIN_THREAD,
            shift = At.Shift.AFTER), cancellable = true)
    private void academy$blockControlledUseItem(ServerboundUseItemPacket ignoredPacket, CallbackInfo ci) {
        if (academy$blocksUntrustedAction()) ci.cancel();
    }

    @Inject(method = "handleSetCarriedItem", at = @At(value = "INVOKE", target = ENSURE_MAIN_THREAD,
            shift = At.Shift.AFTER), cancellable = true)
    private void academy$blockControlledHotbar(ServerboundSetCarriedItemPacket ignoredPacket, CallbackInfo ci) {
        if (academy$blocksUntrustedAction()) ci.cancel();
    }

    @Inject(method = "handlePlayerCommand", at = @At(value = "INVOKE", target = ENSURE_MAIN_THREAD,
            shift = At.Shift.AFTER), cancellable = true)
    private void academy$blockControlledPlayerCommand(
            ServerboundPlayerCommandPacket ignoredPacket,
            CallbackInfo ci
    ) {
        if (academy$blocksUntrustedAction()) ci.cancel();
    }

    @Inject(method = "handlePlayerAbilities", at = @At(value = "INVOKE", target = ENSURE_MAIN_THREAD,
            shift = At.Shift.AFTER), cancellable = true)
    private void academy$blockControlledPlayerAbilities(
            ServerboundPlayerAbilitiesPacket ignoredPacket,
            CallbackInfo ci
    ) {
        if (academy$blocksUntrustedAction()) ci.cancel();
    }

    private boolean academy$blocksUntrustedAction() {
        var player = ServerGamePacketListenerImpl.class.cast(this).player;
        var context = (MinecraftServerContext) player.level().getServer();
        var temporallyPaused = context.hasAcademyCraftServer()
                && !((TemporalRuntime) context.getAcademyCraftServer()
                .getTemporalService()).isPlayerActionTick(player);
        return PlayerControlSessionManager.blocksUntrustedWorldAction(player)
                || MentalControlRuntime
                .isFrozen(player)
                || temporallyPaused
                || AbilityHitEffects.isParalyzed(player);
    }
}
