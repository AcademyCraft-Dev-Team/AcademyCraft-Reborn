package org.academy.internal.common.network;

import net.minecraft.core.UUIDUtil;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.server.time.TemporalTimeline.Profile;
import org.academy.api.server.time.TemporalTimeline;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.UUID;

public record TemporalReplayState(Identifier dimension, UUID id, TemporalTimeline.Mode mode,
                                  long firstTick, double time, @Nullable UUID subject, Vec3 center, double radius,
                                  Profile profile)
        implements CustomPacketPayload {
    public static final Type<TemporalReplayState> TYPE = new Type<>(AcademyCraft.academy("temporal_replay"));
    public static final StreamCodec<FriendlyByteBuf, TemporalReplayState> CODEC =
            StreamCodec.of((buf, state) -> state.write(buf), TemporalReplayState::read);

    public TemporalReplayState(Identifier dimension, UUID id, TemporalTimeline.Mode mode,
                               long firstTick, double time, @Nullable UUID subject, Vec3 center, double radius) {
        this(dimension, id, mode, firstTick, time, subject, center, radius, Profile.MOTION);
    }

    public TemporalReplayState {
        Objects.requireNonNull(profile);
        if (firstTick < 0 || !Double.isFinite(time) || time < firstTick || time - firstTick > TemporalTimeline.MAX_TICKS
                || !Double.isFinite(center.lengthSqr()) || !Double.isFinite(radius)
                || radius < 0 || radius > TemporalTimeline.MAX_RADIUS
                || (subject != null && radius != 0) || (radius == 0 && !Vec3.ZERO.equals(center))) {
            throw new IllegalArgumentException("Invalid temporal replay cursor or scope");
        }
    }

    public boolean dimensionWide() {
        return subject == null && radius == 0;
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeIdentifier(dimension);
        UUIDUtil.STREAM_CODEC.encode(buf, id);
        buf.writeVarInt(mode.ordinal());
        buf.writeVarLong(firstTick);
        buf.writeDouble(time);
        buf.writeBoolean(subject != null);
        if (subject != null) UUIDUtil.STREAM_CODEC.encode(buf, subject);
        else {
            buf.writeDouble(center.x);
            buf.writeDouble(center.y);
            buf.writeDouble(center.z);
            buf.writeDouble(radius);
        }

        if (profile != Profile.MOTION) buf.writeVarInt(profile.ordinal());
    }

    private static TemporalReplayState read(FriendlyByteBuf buf) {
        var dimension = buf.readIdentifier();
        var id = UUIDUtil.STREAM_CODEC.decode(buf);
        var mode = TemporalTimeline.Mode.values()[buf.readVarInt()];
        long first = buf.readVarLong();
        double time = buf.readDouble();
        boolean entity = buf.readBoolean();
        return new TemporalReplayState(dimension, id, mode, first, time,
                entity ? UUIDUtil.STREAM_CODEC.decode(buf) : null,
                entity ? Vec3.ZERO : new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                entity ? 0 : buf.readDouble(), buf.isReadable() ? Profile.values()[buf.readVarInt()] : Profile.MOTION);
    }

    @Override
    public Type<TemporalReplayState> type() {
        return TYPE;
    }
}
