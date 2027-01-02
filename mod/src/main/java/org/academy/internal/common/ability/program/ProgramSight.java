package org.academy.internal.common.ability.program;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.ability.WorldBlockTargets;
import org.misaka.api.common.network.packet.Serverbound;

import java.util.WeakHashMap;

public final class ProgramSight {
    private static final int EXPIRY_TICKS = 6;
    private static final WeakHashMap<ServerPlayer, Sample> OFFSETS = new WeakHashMap<>();

    private ProgramSight() {
    }

    public static boolean validOffset(Vec3 offset) {
        return offset.lengthSqr() <= 0.75 * 0.75 && Math.abs(offset.y) <= 0.35;
    }

    static void accept(ServerPlayer player, Vec3 offset) {
        if (player.getPose() != Pose.SWIMMING || !validOffset(offset) || offset.lengthSqr() < 1.0e-6) {
            OFFSETS.remove(player);
            return;
        }
        var previous = OFFSETS.get(player);
        if (previous == null || previous.tick() != player.tickCount) {
            OFFSETS.put(player, new Sample(player.level().dimension(), player.tickCount, offset));
        }
    }

    static Vec3 eye(ServerPlayer player) {
        var eye = player.getEyePosition();
        var sample = OFFSETS.get(player);
        if (sample == null) return eye;
        if (player.getPose() != Pose.SWIMMING || sample.dimension() != player.level().dimension()
                || player.tickCount < sample.tick() || player.tickCount - sample.tick() > EXPIRY_TICKS) {
            OFFSETS.remove(player);
            return eye;
        }
        var shifted = eye.add(sample.offset());
        if (!player.getBoundingBox().inflate(0.4, 0.15, 0.4).contains(shifted)
                || !WorldBlockTargets.hasChunkAt(player.level(), BlockPos.containing(shifted))
                || WorldBlockTargets.clip(player, eye, shifted, ClipContext.Block.COLLIDER).hit()) return eye;
        return shifted;
    }

    static Vec3 direction(ServerPlayer player) {
        return Vec3.directionFromRotation(player.getXRot(), player.getYRot());
    }

    private record Sample(ResourceKey<Level> dimension, int tick, Vec3 offset) {
    }

    public static final class OffsetPacket implements Serverbound {
        public static final StreamCodec<ByteBuf, OffsetPacket> CODEC = StreamCodec.of(
                (buf, packet) -> buf.writeFloat((float) packet.offset.x).writeFloat((float) packet.offset.y)
                        .writeFloat((float) packet.offset.z),
                buf -> new OffsetPacket(new Vec3(buf.readFloat(), buf.readFloat(), buf.readFloat())));
        final Vec3 offset;

        public OffsetPacket(Vec3 offset) {
            this.offset = offset;
        }
    }
}
