package org.academy.internal.common.network.misaka;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import org.academy.internal.server.misaka.ServerMisakaComputeAccess;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Serverbound;
import org.misaka.api.server.network.ServerReceiveContext;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class SetMisakaDeviceAllocationPacket
        implements Serverbound {
    public static final StreamCodec<ByteBuf, SetMisakaDeviceAllocationPacket> CODEC = StreamCodec.of(
            SetMisakaDeviceAllocationPacket::encode,
            SetMisakaDeviceAllocationPacket::decode
    );
    private static final int MAX_ENTRIES = 256;
    private static final int MAX_ID_LENGTH = 256;
    private static boolean serverInitialized;

    private final List<DevicePercent> percents;

    public SetMisakaDeviceAllocationPacket(@Nullable List<DevicePercent> percents) {
        this.percents = percents == null ? List.of() : List.copyOf(percents);
    }

    private static void encode(ByteBuf buf, SetMisakaDeviceAllocationPacket packet) {
        ByteBufCodecs.VAR_INT.encode(buf, packet.percents.size());
        for (var entry : packet.percents) {
            ByteBufCodecs.stringUtf8(MAX_ID_LENGTH).encode(buf, entry.id().toString());
            ByteBufCodecs.VAR_INT.encode(buf, entry.percent());
        }
    }

    private static SetMisakaDeviceAllocationPacket decode(ByteBuf buf) {
        int count = ByteBufCodecs.VAR_INT.decode(buf);
        if (count < 0 || count > MAX_ENTRIES || buf.readableBytes() < count * 2) {
            throw new IllegalArgumentException("Invalid Misaka device allocation count: " + count);
        }
        var list = new ArrayList<DevicePercent>(count);
        var idCodec = ByteBufCodecs.stringUtf8(MAX_ID_LENGTH);
        for (int i = 0; i < count; i++) {
            var id = ResourceLocation.tryParse(idCodec.decode(buf));
            if (id == null) {
                throw new IllegalArgumentException("Invalid Misaka device identifier");
            }
            int percent = ByteBufCodecs.VAR_INT.decode(buf);
            list.add(new DevicePercent(id, percent));
        }
        return new SetMisakaDeviceAllocationPacket(list);
    }

    public static synchronized void initServer() {
        if (serverInitialized) {
            return;
        }
        serverInitialized = true;
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public List<DevicePercent> percents() {
        return percents;
    }

    public static final class Server {
        private Server() {
        }

        @SubscribePacket
        public static void handle(SetMisakaDeviceAllocationPacket packet, ServerReceiveContext received) {
            var player = received.player();
            Map<ResourceLocation, Integer> map = new LinkedHashMap<>();
            for (var entry : packet.percents()) {
                if (entry.id() != null) {
                    map.put(entry.id(), entry.percent());
                }
            }
            ServerMisakaComputeAccess.INSTANCE.setDeviceAllocations(player, map);
        }
    }

    public record DevicePercent(ResourceLocation id, int percent) {
    }
}
