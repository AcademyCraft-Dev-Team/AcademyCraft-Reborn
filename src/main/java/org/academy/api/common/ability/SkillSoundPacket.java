package org.academy.api.common.ability;

import io.netty.buffer.ByteBuf;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import org.academy.internal.common.network.PacketTypes;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

@PacketTarget(ThreadType.CLIENT)
public final class SkillSoundPacket extends Packet<ClientPacketListener, SkillSoundPacket> {
    public enum Action {
        START, LOOP, STOP
    }

    public static final StreamCodec<ByteBuf, SkillSoundPacket> CODEC = StreamCodec.composite(
            Identifier.STREAM_CODEC, packet -> packet.dimension,
            ByteBufCodecs.VAR_INT, packet -> packet.entityId,
            Identifier.STREAM_CODEC, packet -> packet.sound,
            ByteBufCodecs.idMapper(id -> Action.values()[id], Action::ordinal), packet -> packet.action,
            SkillSoundPacket::new
    );

    public final Identifier dimension;
    public final int entityId;
    public final Identifier sound;
    public final Action action;

    public SkillSoundPacket(Identifier dimension, int entityId, Identifier sound, Action action) {
        this.dimension = dimension;
        this.entityId = entityId;
        this.sound = sound;
        this.action = action;
    }

    @Override
    public PacketType<ClientPacketListener, SkillSoundPacket> getPacketType() {
        return PacketTypes.SKILL_SOUND.get();
    }
}
