package org.academy.internal.common.ability.teleport.chunk;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapPackets.TravelPacket.Phase;
import org.academy.internal.common.ability.teleport.targeting.TeleportSync;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.common.sounds.SoundEvents;
import org.jspecify.annotations.Nullable;
import org.misaka.api.common.network.packet.S2CPacket;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

final class ChunkLeapTravel {
    private ChunkLeapTravel() {}

    static @Nullable Entity move(Entity subject, ServerLevel target, Vec3 position, boolean absoluteRotation) {
        return move(subject, target, position, absoluteRotation, null);
    }

    static @Nullable Entity move(Entity subject, ServerLevel target, Vec3 position, boolean absoluteRotation,
                                 @Nullable Collection<ServerPlayer> carried) {
        var crossing = subject.level() != target;
        if (!(subject instanceof ServerPlayer) && !subject.isVehicle() && !crossing) {
            return TeleportSync.teleportInstantlyAndResolve(subject, target, position);
        }
        if (EntityMotionGuard.shouldBlockTeleport(subject, position)) return null;
        var carriers = new ArrayList<ServerPlayer>();
        if (subject instanceof ServerPlayer player) carriers.add(player);
        if (subject.isVehicle()) {
            for (var passenger : subject.getIndirectPassengers()) {
                if (passenger instanceof ServerPlayer player) carriers.add(player);
            }
        }
        if (crossing && subject.level() instanceof ServerLevel source) {
            for (var observer : source.players()) {
                if (observer.isSpectator() && observer.getCamera().getRootVehicle() == subject
                        && !carriers.contains(observer)) carriers.add(observer);
            }
        }
        for (var player : carriers) notify(player, target, carried == null ? Phase.BEGIN : Phase.BEGIN_SWAP);
        Entity arrived = null;
        try {
            arrived = absoluteRotation
                    ? TeleportSync.teleportInstantlyAndResolve(subject, target, position, subject.getYRot(), subject.getXRot())
                    : TeleportSync.teleportInstantlyAndResolve(subject, target, position);
            return arrived;
        } finally {
            for (var player : carriers) {
                if (arrived != null && player.level() == target) {
                    if (carried != null) carried.add(player);
                    send(player, new ClientboundSoundPacket(SoundEvents.SELF_TELEPORT, SoundSource.PLAYERS,
                            player.getX(), player.getY(), player.getZ(), 1, 1, player.getRandom().nextLong()));
                } else {
                    notify(player, target, Phase.CANCEL);
                }
            }
        }
    }

    static void terrainSent(ServerPlayer player) {
        notify(player, player.level(), Phase.TERRAIN_SENT);
    }

    private static void notify(ServerPlayer player, ServerLevel target, Phase phase) {
        // A vanilla bundle is dispatched on the packet queue, before the immediately following
        // respawn. A standalone Misaka payload instead runs on the later client task queue.
        var payload = new S2CPacket(new ChunkLeapPackets.TravelPacket(target.dimension().identifier(), phase));
        @SuppressWarnings("unchecked")
        var packet = (Packet<? super ClientGamePacketListener>) (Packet<?>) payload;
        send(player, new ClientboundBundlePacket(List.of(packet)));
    }

    private static void send(ServerPlayer player, Packet<?> packet) {
        if (player.connection == null || player.hasDisconnected()) return;
        try {
            player.connection.send(packet);
        } catch (RuntimeException error) {
            AcademyCraft.LOGGER.warn("Could not send leap presentation to {}", player.getUUID(), error);
        }
    }
}
