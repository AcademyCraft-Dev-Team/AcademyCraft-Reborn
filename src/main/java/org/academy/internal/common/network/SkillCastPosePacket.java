package org.academy.internal.common.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.SkillCastPoseId;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.Objects;

/** S2C presentation state. An active loop refresh extends its duration without restarting the clip. */
@PacketTarget(ThreadType.CLIENT)
public final class SkillCastPosePacket extends Packet<ClientPacketListener, SkillCastPosePacket> {
    public static final byte FLAG_ACTIVE = 1;
    public static final byte FLAG_LOOPING = 1 << 1;
    public static final byte FLAG_MIRROR_HAND = 1 << 2;
    public static final byte FLAG_CHARGING = 1 << 3;
    private static final int ALL_FLAGS = FLAG_ACTIVE | FLAG_LOOPING | FLAG_MIRROR_HAND | FLAG_CHARGING;
    public static final int MAX_DURATION_TICKS = 200;

    public static final StreamCodec<ByteBuf, SkillCastPosePacket> CODEC = StreamCodec.of((buf, packet) -> {
        Identifier.STREAM_CODEC.encode(buf, packet.dimension);
        ByteBufCodecs.VAR_INT.encode(buf, packet.actorEntityId);
        buf.writeByte(packet.pose.ordinal());
        buf.writeByte(packet.flags);
        ByteBufCodecs.VAR_INT.encode(buf, packet.durationTicks);
        buf.writeFloat(packet.rollRadians);
        buf.writeByte(encodeChargeByte(packet.chargeProgress));
    }, buf -> {
        var dimension = Identifier.STREAM_CODEC.decode(buf);
        int actorEntityId = ByteBufCodecs.VAR_INT.decode(buf);
        int ordinal = buf.readUnsignedByte();
        var pose = SkillCastPoseId.fromOrdinal(ordinal);
        if (pose.ordinal() != ordinal) throw new IllegalArgumentException("Invalid cast pose ordinal: " + ordinal);
        return new SkillCastPosePacket(dimension, actorEntityId, pose, buf.readByte(),
                ByteBufCodecs.VAR_INT.decode(buf), buf.readFloat(), decodeChargeByte(buf.readUnsignedByte()));
    });

    public final Identifier dimension;
    public final int actorEntityId;
    public final SkillCastPoseId pose;
    public final byte flags;
    public final int durationTicks;
    public final float rollRadians;
    public final float chargeProgress;

    public SkillCastPosePacket(Identifier dimension, int actorEntityId, SkillCastPoseId pose, byte flags,
                               int durationTicks, float rollRadians) {
        this(dimension, actorEntityId, pose, flags, durationTicks, rollRadians, 0.0f);
    }

    public SkillCastPosePacket(Identifier dimension, int actorEntityId, SkillCastPoseId pose, byte flags,
                               int durationTicks, float rollRadians, float chargeProgress) {
        if (actorEntityId < 0 || durationTicks < 0 || durationTicks > MAX_DURATION_TICKS
                || (flags & ~ALL_FLAGS) != 0 || !Float.isFinite(rollRadians)
                || !Float.isFinite(chargeProgress) || chargeProgress < 0.0f || chargeProgress > 1.0f) {
            throw new IllegalArgumentException("Invalid cast pose payload");
        }
        boolean active = (flags & FLAG_ACTIVE) != 0;
        boolean looping = (flags & FLAG_LOOPING) != 0;
        boolean charging = (flags & FLAG_CHARGING) != 0;
        if (active && pose == SkillCastPoseId.NONE) {
            throw new IllegalArgumentException("Active cast pose cannot be NONE");
        }
        if (!active && (looping || charging || durationTicks != 0)) {
            throw new IllegalArgumentException("Inactive cast pose cannot carry looping, charging, or duration");
        }
        if (charging && !looping) {
            throw new IllegalArgumentException("Charging cast pose requires FLAG_LOOPING");
        }
        if (!charging && chargeProgress != 0.0f) {
            throw new IllegalArgumentException("Non-charging cast pose cannot carry non-zero chargeProgress");
        }
        this.dimension = Objects.requireNonNull(dimension);
        this.actorEntityId = actorEntityId;
        this.pose = Objects.requireNonNull(pose);
        this.flags = flags;
        this.durationTicks = durationTicks;
        this.rollRadians = rollRadians;
        this.chargeProgress = chargeProgress;
    }

    static int encodeChargeByte(float progress) {
        return Math.round(Math.clamp(progress, 0.0f, 1.0f) * 255.0f);
    }

    static float decodeChargeByte(int unsignedByte) {
        return unsignedByte / 255.0f;
    }

    @Override
    public PacketType<ClientPacketListener, SkillCastPosePacket> getPacketType() {
        return PacketTypes.SKILL_CAST_POSE.get();
    }
}
