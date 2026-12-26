package org.academy.internal.common.network.misaka;

import io.netty.buffer.ByteBuf;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.academy.internal.client.misaka.MisakaEquipmentClient;
import org.academy.internal.common.network.PacketTypes;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@PacketTarget(ThreadType.CLIENT)
public final class MisakaEquipmentStatePacket extends Packet<ClientPacketListener, MisakaEquipmentStatePacket> {
    public record Row(boolean worn, boolean enabled, float mskPerSecond) {
    }

    public static final StreamCodec<ByteBuf, MisakaEquipmentStatePacket> CODEC = StreamCodec.of(
            (buf, packet) -> {
                for (var row : packet.rows) {
                    buf.writeBoolean(row.worn());
                    buf.writeBoolean(row.enabled());
                    buf.writeFloat(row.mskPerSecond());
                }
                ByteBufCodecs.VAR_INT.encode(buf, packet.targetId);
                buf.writeBoolean(packet.targetUuid != null);
                if (packet.targetUuid != null) MisakaPacketCodecs.encodeUuid(buf, packet.targetUuid);
            }, buf -> {
                var rows = new ArrayList<Row>();
                for (int index = 0; index < 3; index++) rows.add(new Row(buf.readBoolean(), buf.readBoolean(), buf.readFloat()));
                int target = ByteBufCodecs.VAR_INT.decode(buf);
                return new MisakaEquipmentStatePacket(rows, target,
                        buf.readBoolean() ? MisakaPacketCodecs.decodeUuid(buf) : null);
            });
    private static boolean initialized;
    private final List<Row> rows;
    private final int targetId;
    private final @Nullable UUID targetUuid;

    public MisakaEquipmentStatePacket(List<Row> rows, int targetId, @Nullable UUID targetUuid) {
        if (rows.size() != 3) throw new IllegalArgumentException("Expected three equipment rows");
        this.rows = List.copyOf(rows);
        this.targetId = targetId;
        this.targetUuid = targetUuid;
    }

    public List<Row> rows() { return rows; }
    public int targetId() { return targetId; }
    public @Nullable UUID targetUuid() { return targetUuid; }

    public static synchronized void initClient() {
        if (initialized) return;
        initialized = true;
        MisakaNetworkClient.NETWORK_MANAGER.register(Client.class);
    }

    @Override
    public @NonNull PacketType<ClientPacketListener, MisakaEquipmentStatePacket> getPacketType() {
        return PacketTypes.MISAKA_EQUIPMENT_STATE.get();
    }

    public static final class Client {
        @SubscribePacket
        public static void handle(MisakaEquipmentStatePacket packet) {
            MisakaEquipmentClient.apply(packet);
        }
    }
}
