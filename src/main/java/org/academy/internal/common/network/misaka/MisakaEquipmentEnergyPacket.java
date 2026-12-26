package org.academy.internal.common.network.misaka;

import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.academy.api.server.wireless.EquipmentEnergy;
import org.academy.api.server.wireless.SatelliteEnergyService;
import org.academy.internal.client.misaka.MisakaEquipmentEnergyClient;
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
public final class MisakaEquipmentEnergyPacket extends Packet<ClientPacketListener, MisakaEquipmentEnergyPacket> {
    public static final int MAX_ROWS = 128;
    public static final StreamCodec<ByteBuf, MisakaEquipmentEnergyPacket> CODEC = StreamCodec.of(
            MisakaEquipmentEnergyPacket::encode, MisakaEquipmentEnergyPacket::decode);
    private static boolean initialized;

    private final boolean enabled;
    private final @Nullable UUID networkId;
    private final String state;
    private final int chargeLimit;
    private final int transferred;
    private final List<SatelliteEnergyService.Network> networks;
    private final List<EquipmentEnergy.StoredEnergy> equipment;

    public MisakaEquipmentEnergyPacket(boolean enabled, @Nullable UUID networkId, String state, int transferred, int chargeLimit,
                                       List<SatelliteEnergyService.Network> networks,
                                       List<EquipmentEnergy.StoredEnergy> equipment) {
        this.enabled = enabled;
        this.networkId = networkId;
        this.state = state;
        this.chargeLimit = Math.max(0, chargeLimit);
        this.transferred = Math.max(0, transferred);
        this.networks = List.copyOf(networks.subList(0, Math.min(MAX_ROWS, networks.size())));
        this.equipment = List.copyOf(equipment.subList(0, Math.min(MAX_ROWS, equipment.size())));
    }

    public boolean enabled() { return enabled; }
    public @Nullable UUID networkId() { return networkId; }
    public String state() { return state; }
    public int chargeLimit() { return chargeLimit; }
    public int transferred() { return transferred; }
    public List<SatelliteEnergyService.Network> networks() { return networks; }
    public List<EquipmentEnergy.StoredEnergy> equipment() { return equipment; }

    private static void encode(ByteBuf buf, MisakaEquipmentEnergyPacket packet) {
        buf.writeBoolean(packet.enabled);
        buf.writeBoolean(packet.networkId != null);
        if (packet.networkId != null) MisakaPacketCodecs.encodeUuid(buf, packet.networkId);
        ByteBufCodecs.STRING_UTF8.encode(buf, packet.state);
        ByteBufCodecs.VAR_INT.encode(buf, packet.chargeLimit);
        ByteBufCodecs.VAR_INT.encode(buf, packet.transferred);
        ByteBufCodecs.VAR_INT.encode(buf, packet.networks.size());
        for (var network : packet.networks) {
            MisakaPacketCodecs.encodeUuid(buf, network.id());
            ByteBufCodecs.STRING_UTF8.encode(buf, network.name());
            buf.writeBoolean(network.canRename());
        }
        ByteBufCodecs.VAR_INT.encode(buf, packet.equipment.size());
        for (var item : packet.equipment) {
            ByteBufCodecs.STRING_UTF8.encode(buf, item.slot());
            ByteBufCodecs.STRING_UTF8.encode(buf, item.nameKey());
            ByteBufCodecs.VAR_INT.encode(buf, item.stored());
            ByteBufCodecs.VAR_INT.encode(buf, item.capacity());
        }
    }

    private static MisakaEquipmentEnergyPacket decode(ByteBuf buf) {
        boolean enabled = buf.readBoolean();
        UUID network = buf.readBoolean() ? MisakaPacketCodecs.decodeUuid(buf) : null;
        String state = ByteBufCodecs.STRING_UTF8.decode(buf);
        int limit = ByteBufCodecs.VAR_INT.decode(buf);
        int transferred = ByteBufCodecs.VAR_INT.decode(buf);
        int count = count(buf);
        var networks = new ArrayList<SatelliteEnergyService.Network>(count);
        for (int index = 0; index < count; index++) {
            networks.add(new SatelliteEnergyService.Network(MisakaPacketCodecs.decodeUuid(buf),
                    ByteBufCodecs.STRING_UTF8.decode(buf), buf.readBoolean()));
        }
        count = count(buf);
        var equipment = new ArrayList<EquipmentEnergy.StoredEnergy>(count);
        for (int index = 0; index < count; index++) {
            equipment.add(new EquipmentEnergy.StoredEnergy(ByteBufCodecs.STRING_UTF8.decode(buf),
                    ByteBufCodecs.STRING_UTF8.decode(buf), ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf)));
        }
        return new MisakaEquipmentEnergyPacket(enabled, network, state, transferred, limit, networks, equipment);
    }

    private static int count(ByteBuf buf) {
        int count = ByteBufCodecs.VAR_INT.decode(buf);
        if (count < 0 || count > MAX_ROWS) throw new DecoderException("Invalid equipment energy row count");
        return count;
    }

    public static synchronized void initClient() {
        if (initialized) return;
        initialized = true;
        MisakaNetworkClient.NETWORK_MANAGER.register(Client.class);
    }

    @Override
    public @NonNull PacketType<ClientPacketListener, MisakaEquipmentEnergyPacket> getPacketType() {
        return PacketTypes.MISAKA_EQUIPMENT_ENERGY.get();
    }

    public static final class Client {
        @SubscribePacket
        public static void handle(MisakaEquipmentEnergyPacket packet) {
            MisakaEquipmentEnergyClient.apply(packet);
        }
    }
}
