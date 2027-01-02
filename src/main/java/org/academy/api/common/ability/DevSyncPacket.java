package org.academy.api.common.ability;

import org.misaka.api.common.network.packet.Clientbound;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

public class DevSyncPacket implements Clientbound {
    public static final StreamCodec<ByteBuf, DevSyncPacket> CODEC = StreamCodec.composite(
            ByteBufCodecs.INT,
            DevSyncPacket::getStateOrdinal,
            ByteBufCodecs.FLOAT,
            DevSyncPacket::getProgress,
            ByteBufCodecs.STRING_UTF8,
            DevSyncPacket::getTargetId,
            ByteBufCodecs.STRING_UTF8,
            DevSyncPacket::getMessage,
            DevSyncPacket::new
    );

    private final int stateOrdinal;
    private final float progress;
    private final String targetId;
    private final String message;

    public DevSyncPacket(int stateOrdinal, float progress, String targetId, String message) {
        this.stateOrdinal = stateOrdinal;
        this.progress = progress;
        this.targetId = targetId;
        this.message = message;
    }

    public DevSyncPacket(DevState state, float progress, String targetId, String message) {
        this(state.ordinal(), progress, targetId, message);
    }

    public int getStateOrdinal() {
        return stateOrdinal;
    }

    public DevState getState() {
        return DevState.values()[stateOrdinal];
    }

    public float getProgress() {
        return progress;
    }

    public String getTargetId() {
        return targetId;
    }

    public String getMessage() {
        return message;
    }
}
