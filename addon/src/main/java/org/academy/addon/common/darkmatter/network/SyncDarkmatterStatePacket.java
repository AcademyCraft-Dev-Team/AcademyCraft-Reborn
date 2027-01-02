package org.academy.addon.common.darkmatter.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.academy.api.common.network.AcademyStreamCodecs;
import org.misaka.api.common.network.packet.Clientbound;

public record SyncDarkmatterStatePacket(int abilityLevel, int totalPoints, int alphaPoints,
                                        boolean gammaActive, float naturalMatter, float createdMatter,
                                        float reservedMatter) implements Clientbound {
    public static final StreamCodec<ByteBuf, SyncDarkmatterStatePacket> CODEC = AcademyStreamCodecs.composite(
            ByteBufCodecs.VAR_INT, SyncDarkmatterStatePacket::abilityLevel,
            ByteBufCodecs.VAR_INT, SyncDarkmatterStatePacket::totalPoints,
            ByteBufCodecs.VAR_INT, SyncDarkmatterStatePacket::alphaPoints,
            ByteBufCodecs.BOOL, SyncDarkmatterStatePacket::gammaActive,
            ByteBufCodecs.FLOAT, SyncDarkmatterStatePacket::naturalMatter,
            ByteBufCodecs.FLOAT, SyncDarkmatterStatePacket::createdMatter,
            ByteBufCodecs.FLOAT, SyncDarkmatterStatePacket::reservedMatter,
            SyncDarkmatterStatePacket::new
    );

    public SyncDarkmatterStatePacket {
        abilityLevel = Math.clamp(abilityLevel, 0, 5);
        totalPoints = Math.max(0, totalPoints);
        alphaPoints = Math.clamp(alphaPoints, 0, totalPoints);
        naturalMatter = finite(naturalMatter);
        createdMatter = finite(createdMatter);
        reservedMatter = finite(reservedMatter);
    }

    private static float finite(float value) {
        return Float.isFinite(value) ? Math.max(0.0f, value) : 0.0f;
    }
}
