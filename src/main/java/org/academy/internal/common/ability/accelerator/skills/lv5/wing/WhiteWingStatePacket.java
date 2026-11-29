package org.academy.internal.common.ability.accelerator.skills.lv5.wing;

import io.netty.buffer.ByteBuf;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.client.render.vfx.WhiteWingVfxClient;
import org.academy.internal.common.network.PacketTypes;
import org.misaka.MisakaNetworkClient;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.List;
import java.util.UUID;

/** Identity and generation protect against late packets and entity-id reuse. Geometry is server clipped. */
@PacketTarget(ThreadType.CLIENT)
public final class WhiteWingStatePacket extends Packet<ClientPacketListener, WhiteWingStatePacket> {
    public static final int MAX_VISUAL_TARGETS = 256;
    private static final StreamCodec<ByteBuf, List<Integer>> TARGETS_CODEC =
            ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(MAX_VISUAL_TARGETS));

    public record State(int entityId, UUID uuid, long epoch, long sequence, long tick, boolean active,
                        int action, List<Integer> guardedIds, Vec3 start, Vec3 end, int blade, float impact) {}

    public static final StreamCodec<ByteBuf, WhiteWingStatePacket> CODEC = StreamCodec.of((buf, packet) -> {
        var s = packet.state;
        ByteBufCodecs.VAR_INT.encode(buf, s.entityId());
        buf.writeLong(s.uuid().getMostSignificantBits());
        buf.writeLong(s.uuid().getLeastSignificantBits());
        buf.writeLong(s.epoch()); buf.writeLong(s.sequence()); buf.writeLong(s.tick());
        buf.writeBoolean(s.active()); buf.writeByte(s.action()); TARGETS_CODEC.encode(buf, s.guardedIds());
        writeVec(buf, s.start()); writeVec(buf, s.end());
        buf.writeInt(s.blade()); buf.writeFloat(s.impact());
    }, buf -> new WhiteWingStatePacket(new State(ByteBufCodecs.VAR_INT.decode(buf),
            new UUID(buf.readLong(), buf.readLong()), buf.readLong(), buf.readLong(), buf.readLong(),
            buf.readBoolean(), buf.readByte(), TARGETS_CODEC.decode(buf), readVec(buf), readVec(buf),
            buf.readInt(), buf.readFloat())));

    private final State state;
    public WhiteWingStatePacket(State state) { this.state = state; }
    private static void writeVec(ByteBuf buf, Vec3 value) {
        buf.writeDouble(value.x); buf.writeDouble(value.y); buf.writeDouble(value.z);
    }
    private static Vec3 readVec(ByteBuf buf) { return new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()); }
    @Override public PacketType<ClientPacketListener, WhiteWingStatePacket> getPacketType() {
        return PacketTypes.WHITE_WING_STATE.get();
    }
    public static void initClient() { MisakaNetworkClient.NETWORK_MANAGER.register(Client.class); }
    public static final class Client {
        @SubscribePacket public static void receive(WhiteWingStatePacket packet) { WhiteWingVfxClient.receive(packet.state); }
    }
}
