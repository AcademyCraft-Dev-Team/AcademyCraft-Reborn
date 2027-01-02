package org.academy.internal.common.attribute;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.academy.api.common.attribute.AbilityFactor;
import org.academy.internal.server.ability.AbilitySystemServer;
import org.jspecify.annotations.Nullable;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Clientbound;
import org.misaka.api.common.network.packet.Serverbound;
import org.misaka.api.server.network.ServerReceiveContext;

public final class PropsPackets {
    private PropsPackets() {
    }

    public static final class Server {
        private Server() {
        }

        @SubscribePacket
        public static void setLock(SetLockPacket packet, ServerReceiveContext received) {
            var player = received.player();
            var factor = AbilityFactor.byOrdinal(packet.factorOrdinal);
            if (factor == null) return;
            AbilitySystemServer.getSystem(player).getPropsManager()
                    .setLocked(player, factor, packet.locked);
        }

        @SubscribePacket
        public static void start(StartPacket packet, ServerReceiveContext received) {
            var player = received.player();
            AbilitySystemServer.getSystem(player).getPropsManager().start(player);
        }

        @SubscribePacket
        public static void requestSync(RequestSyncPacket packet, ServerReceiveContext received) {
            var player = received.player();
            AbilitySystemServer.getSystem(player).getPropsManager().requestSync(player, packet.clientState());
        }
    }

    public static final class RequestSyncPacket implements Serverbound {
        public static final StreamCodec<ByteBuf, RequestSyncPacket> CODEC = SyncPacket.CODEC.map(
                RequestSyncPacket::new, RequestSyncPacket::clientState);
        private final SyncPacket clientState;

        public RequestSyncPacket(SyncPacket clientState) {
            this.clientState = clientState;
        }

        public SyncPacket clientState() {
            return clientState;
        }
    }

    public static final class SyncPacket implements Clientbound {
        public static final StreamCodec<ByteBuf, SyncPacket> CODEC = StreamCodec.of(
                (buf, packet) -> {
                    for (var value : packet.values) buf.writeDouble(value);
                    ByteBufCodecs.VAR_INT.encode(buf, packet.lockedMask);
                    ByteBufCodecs.BOOL.encode(buf, packet.started);
                },
                buf -> {
                    var values = new double[AbilityFactor.values().length];
                    for (var i = 0; i < values.length; i++) values[i] = buf.readDouble();
                    return new SyncPacket(
                            values,
                            ByteBufCodecs.VAR_INT.decode(buf),
                            ByteBufCodecs.BOOL.decode(buf)
                    );
                }
        );
        private final double[] values;
        private final int lockedMask;
        private final boolean started;

        public SyncPacket(double @Nullable [] values, int lockedMask, boolean started) {
            this.values = new double[AbilityFactor.values().length];
            if (values != null) {
                System.arraycopy(values, 0, this.values, 0, Math.min(values.length, this.values.length));
            }
            this.lockedMask = lockedMask;
            this.started = started;
        }

        public double[] values() {
            return values.clone();
        }

        public int lockedMask() {
            return lockedMask;
        }

        public boolean started() {
            return started;
        }
    }

    public static final class StartPacket implements Serverbound {
        public static final StartPacket INSTANCE = new StartPacket();
        public static final StreamCodec<ByteBuf, StartPacket> CODEC = StreamCodec.unit(INSTANCE);

        private StartPacket() {
        }
    }

    public static final class SetLockPacket implements Serverbound {
        public static final StreamCodec<ByteBuf, SetLockPacket> CODEC = StreamCodec.of(
                (buf, packet) -> {
                    ByteBufCodecs.VAR_INT.encode(buf, packet.factorOrdinal);
                    ByteBufCodecs.BOOL.encode(buf, packet.locked);
                },
                buf -> new SetLockPacket(
                        ByteBufCodecs.VAR_INT.decode(buf),
                        ByteBufCodecs.BOOL.decode(buf)
                )
        );
        private final int factorOrdinal;
        private final boolean locked;

        public SetLockPacket(AbilityFactor factor, boolean locked) {
            this(factor.ordinal(), locked);
        }

        public SetLockPacket(int factorOrdinal, boolean locked) {
            this.factorOrdinal = factorOrdinal;
            this.locked = locked;
        }

        int factorOrdinal() {
            return factorOrdinal;
        }

        boolean locked() {
            return locked;
        }
    }
}
