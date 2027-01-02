package org.academy.internal.common.ability.aeromanip.charge;

import org.misaka.api.server.network.ServerReceiveContext;
import org.misaka.api.common.network.packet.Serverbound;
import org.misaka.api.common.network.packet.Clientbound;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import org.academy.api.common.ability.Skill;
import org.academy.internal.client.ability.aeromanip.AeromanipChargeHud;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.WeakHashMap;

/** Correlates acknowledgements with a gesture, never trusts client charge time. */
public final class AeromanipChargeSync {
    private static final Map<ServerPlayer, Pending> REQUESTS = new WeakHashMap<>();

    private AeromanipChargeSync() {
    }

    @SubscribePacket
    public static void receive(Request request, ServerReceiveContext received) {
        REQUESTS.put(received.player(), new Pending(request.skill, request.gesture));
    }

    public static long takeGesture(ServerPlayer player, Skill skill) {
        var request = REQUESTS.remove(player);
        return request != null && skill.getKeyString().equals(request.skill) ? request.gesture : 0L;
    }

    public static void cancel(ServerPlayer player, long gesture) {
        MisakaNetworkServer.send(player, new State(gesture, -1, true, null));
    }

    public static void send(ServerPlayer player, long gesture, AeromanipChargeTier tier, boolean released) {
        MisakaNetworkServer.send(player, new State(gesture, tier.ordinal(), released, null));
    }

    public static void sendQuote(ServerPlayer player, long gesture, AeromanipChargeTier tier, Quote quote) {
        MisakaNetworkServer.send(player, new State(gesture, tier.ordinal(), false, quote));
    }

    public record Quote(int castTier, float ownAir, float reserveAir, float nextCp, float nextAir) {
        private static void encode(ByteBuf buf, Quote quote) {
            buf.writeInt(quote.castTier).writeFloat(quote.ownAir).writeFloat(quote.reserveAir)
                    .writeFloat(quote.nextCp).writeFloat(quote.nextAir);
        }

        private static Quote decode(ByteBuf buf) {
            return new Quote(buf.readInt(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat());
        }
    }

    private record Pending(String skill, long gesture) {
    }

    public static final class Request implements Serverbound {
        public static final StreamCodec<ByteBuf, Request> CODEC = StreamCodec.of(
                (buf, value) -> {
                    ByteBufCodecs.STRING_UTF8.encode(buf, value.skill);
                    buf.writeLong(value.gesture);
                }, buf -> new Request(ByteBufCodecs.STRING_UTF8.decode(buf), buf.readLong()));
        private final String skill;
        private final long gesture;

        public Request(String skill, long gesture) {
            this.skill = skill;
            this.gesture = gesture;
        }
    }

    public static final class State implements Clientbound {
        public static final StreamCodec<ByteBuf, State> CODEC = StreamCodec.of(
                (buf, value) -> {
                    buf.writeLong(value.gesture).writeInt(value.tier).writeBoolean(value.released)
                            .writeBoolean(value.quote != null);
                    if (value.quote != null) Quote.encode(buf, value.quote);
                },
                buf -> new State(buf.readLong(), buf.readInt(), buf.readBoolean(),
                        buf.readBoolean() ? Quote.decode(buf) : null));
        public final long gesture;
        public final int tier;
        public final boolean released;
        public final @Nullable Quote quote;

        private State(long gesture, int tier, boolean released, @Nullable Quote quote) {
            this.gesture = gesture;
            this.tier = tier;
            this.released = released;
            this.quote = quote;
        }
    }

    public static final class Client {
        @SubscribePacket
        public static void receive(State state) {
            AeromanipChargeHud.confirm(state.gesture, state.tier, state.released, state.quote);
        }
    }
}
