package org.academy.internal.common.network.misaka;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import org.academy.api.server.ability.EntityAbilityService;
import org.academy.internal.common.world.entity.misaka.InteractionGate;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.server.misaka.MisakaPanelSupport;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Serverbound;
import org.misaka.api.server.network.ServerReceiveContext;
import java.util.UUID;

public final class SetMisakaAbilityPacket implements Serverbound {
    public static final StreamCodec<ByteBuf, SetMisakaAbilityPacket> CODEC = StreamCodec.composite(
            MisakaPacketCodecs.UUID_STREAM_CODEC, p -> p.entityUuid,
            ByteBufCodecs.STRING_UTF8, p -> p.skill, ByteBufCodecs.BOOL, p -> p.enabled, SetMisakaAbilityPacket::new);
    private static boolean initialized;
    private final UUID entityUuid;
    private final String skill;
    private final boolean enabled;

    public SetMisakaAbilityPacket(UUID entityUuid, String skill, boolean enabled) {
        this.entityUuid = entityUuid;
        this.skill = skill;
        this.enabled = enabled;
    }

    public static synchronized void initServer() {
        if (!initialized) {
            initialized = true;
            MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
        }
    }

    public static final class Server {
        @SubscribePacket
        public static void handle(SetMisakaAbilityPacket packet, ServerReceiveContext received) {
            var player = received.player();
            var session = MisakaPanelSupport.load(player, packet.entityUuid);
            var skill = ResourceLocation.tryParse(packet.skill);
            if (session == null || skill == null || !session.inRange(MisakaSisterEntity.PANEL_RANGE_SQR)
                    || !session.allow(InteractionGate.Intent.STATE)) return;
            var state = EntityAbilityService.inspect(session.sister()).orElse(null);
            if (state == null || !state.knows(skill)) return;
            EntityAbilityService.setEnabled(session.sister(), skill, packet.enabled);
            MisakaPanelSupport.sendPanel(player, session.sister());
        }
    }
}
