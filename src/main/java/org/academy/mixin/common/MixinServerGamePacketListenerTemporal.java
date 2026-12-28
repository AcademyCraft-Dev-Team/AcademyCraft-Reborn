package org.academy.mixin.common;

import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.server.time.TemporalRuntime;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ServerGamePacketListenerImpl.class, priority = 1900)
public abstract class MixinServerGamePacketListenerTemporal {
    @Shadow
    private int tickCount;
    @Unique
    private int academy$lastTemporalCorrection = -20;

    @Unique
    private static TemporalRuntime.@Nullable PlayerSimulationHook academy$playerSimulationHook;

    private static final String ENSURE_MAIN_THREAD =
            "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V";

    @Redirect(
            method = "tickPlayer",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerPlayer;doTick()V"
            )
    )
    private void academy$dispatchTemporalPlayerSimulation(ServerPlayer player) {
        var runtime = academy$runtime(player);
        if (runtime == null) {
            player.doTick();
            return;
        }
        var hook = academy$playerSimulationHook;
        if (hook == null) academy$playerSimulationHook = hook = TemporalRuntime.linkPlayerSimulationHook();
        hook.dispatch(runtime, player, player::doTick);
    }

    @Inject(
            method = "handleMovePlayer",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;hasClientLoaded()Z"
            ),
            cancellable = true
    )
    private void academy$rejectMovementDuringTemporalPause(
            ServerboundMovePlayerPacket packet,
            CallbackInfo ci
    ) {
        var listener = ServerGamePacketListenerImpl.class.cast(this);
        var player = listener.player;
        var runtime = academy$runtime(player);
        if (runtime == null || !runtime.isPlayerSimulationPaused(player)) return;
        double dx = packet.getX(player.getX()) - player.getX();
        double dy = packet.getY(player.getY()) - player.getY();
        double dz = packet.getZ(player.getZ()) - player.getZ();
        if (dx * dx + dy * dy + dz * dz > 1.0E-6D && tickCount - academy$lastTemporalCorrection >= 20) {
            academy$correctTemporalPosition(listener, player);
        }
        ci.cancel();
    }

    @Inject(method = "handleMovePlayer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayer;move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V",
            shift = At.Shift.AFTER), cancellable = true)
    private void academy$correctTemporalBoundary(ServerboundMovePlayerPacket ignoredPacket, CallbackInfo ci) {
        var listener = ServerGamePacketListenerImpl.class.cast(this);
        var player = listener.player;
        var runtime = academy$runtime(player);
        if (runtime == null || !runtime.isPlayerSimulationPaused(player)) return;
        academy$correctTemporalPosition(listener, player);
        player.level().getChunkSource().move(player);
        ci.cancel();
    }

    @Unique
    private void academy$correctTemporalPosition(ServerGamePacketListenerImpl listener, ServerPlayer player) {
        academy$lastTemporalCorrection = tickCount;
        listener.teleport(
                player.getX(),
                player.getY(),
                player.getZ(),
                player.getYRot(),
                player.getXRot()
        );
    }

    @Inject(
            method = "handlePlayerInput",
            at = @At(
                    value = "INVOKE",
                    target = ENSURE_MAIN_THREAD,
                    shift = At.Shift.AFTER
            ),
            cancellable = true
    )
    private void academy$rejectInputDuringTemporalPause(
            ServerboundPlayerInputPacket ignoredPacket,
            CallbackInfo ci
    ) {
        var player = ServerGamePacketListenerImpl.class.cast(this).player;
        var runtime = academy$runtime(player);
        if (runtime != null && runtime.isPlayerSimulationPaused(player)) {
            ci.cancel();
        }
    }

    private static @Nullable TemporalRuntime academy$runtime(ServerPlayer player) {
        var context = (MinecraftServerContext) player.level().getServer();
        if (!context.hasAcademyCraftServer()) return null;
        return (TemporalRuntime) context.getAcademyCraftServer()
                .getTemporalService();
    }
}
