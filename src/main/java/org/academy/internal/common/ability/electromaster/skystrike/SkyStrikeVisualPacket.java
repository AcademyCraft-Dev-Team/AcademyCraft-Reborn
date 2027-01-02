package org.academy.internal.common.ability.electromaster.skystrike;

import org.misaka.api.common.network.packet.Clientbound;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.util.ServerPlayerUtil;
import org.academy.internal.client.render.vfx.SkyStrikeVfxClient;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.annotation.SubscribePacket;

public final class SkyStrikeVisualPacket implements Clientbound {
    public static final double BROADCAST_RANGE = 128.0;
    public static final StreamCodec<ByteBuf, SkyStrikeVisualPacket> CODEC = StreamCodec.of(
            (buffer, packet) -> {
                Vec3.STREAM_CODEC.encode(buffer, packet.impact);
                ByteBufCodecs.LONG.encode(buffer, packet.seed);
                buffer.writeByte(packet.profile.wireId());
                buffer.writeFloat(packet.radius);
            },
            buffer -> new SkyStrikeVisualPacket(
                    Vec3.STREAM_CODEC.decode(buffer),
                    ByteBufCodecs.LONG.decode(buffer),
                    SkyStrikeProfile.fromWireId(buffer.readUnsignedByte()),
                    buffer.isReadable(Float.BYTES) ? buffer.readFloat() : 0
            )
    );
    private static boolean clientInitialized;

    private final Vec3 impact;
    private final long seed;
    private final SkyStrikeProfile profile;
    private final float radius;

    public SkyStrikeVisualPacket(Vec3 impact, long seed, SkyStrikeProfile profile) {
        this(impact, seed, profile, profile.ringEndRadius());
    }

    public SkyStrikeVisualPacket(Vec3 impact, long seed, SkyStrikeProfile profile, float radius) {
        this.radius = Float.isFinite(radius) && radius > 0 ? radius : profile.ringEndRadius();
        this.impact = impact;
        this.seed = seed;
        this.profile = profile == null ? SkyStrikeProfile.LIGHTNING_STORM : profile;
    }

    public static void initClient() {
        if (clientInitialized) return;
        clientInitialized = true;
        MisakaNetworkClient.NETWORK_MANAGER.register(Client.class);
    }

    public static long broadcast(ServerLevel level, Vec3 impact, SkyStrikeProfile profile) {
        return broadcast(level, impact, profile, profile.ringEndRadius());
    }

    public static long broadcast(ServerLevel level, Vec3 impact, SkyStrikeProfile profile, float radius) {
        var seed = level.getRandom().nextLong();
        var packet = new SkyStrikeVisualPacket(impact, seed, profile, radius);
        var rangeSquared = BROADCAST_RANGE * BROADCAST_RANGE;
        for (var observer : level.players()) {
            if (!ServerPlayerUtil.isOnline(observer)) continue;
            if (observer.distanceToSqr(impact) <= rangeSquared) {
                MisakaNetworkServer.send(observer, packet);
            }
        }
        return seed;
    }

    public Vec3 impact() {
        return impact;
    }

    public long seed() {
        return seed;
    }

    public float radius() {
        return radius;
    }

    public SkyStrikeProfile profile() {
        return profile;
    }

    public static final class Client {
        private Client() {
        }

        @SubscribePacket
        public static void handle(SkyStrikeVisualPacket packet) {
            if (packet.impact == null
                    || !Double.isFinite(packet.impact.x)
                    || !Double.isFinite(packet.impact.y)
                    || !Double.isFinite(packet.impact.z)) {
                return;
            }
            var minecraft = Minecraft.getInstance();
            if (minecraft.level == null) return;
            SkyStrikeVfxClient.spawn(packet.impact, packet.seed, packet.profile, packet.radius);
        }
    }
}
