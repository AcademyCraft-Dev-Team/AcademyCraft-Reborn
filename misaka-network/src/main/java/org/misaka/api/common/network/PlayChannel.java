package org.misaka.api.common.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadHandler;

import java.util.function.BiConsumer;

public sealed abstract class PlayChannel<T> {
    private final CustomPacketPayload.Type<Message<T>> type;
    private final StreamCodec<FriendlyByteBuf, Message<T>> codec;
    private final String version;

    private PlayChannel(ResourceLocation id, String version, StreamCodec<FriendlyByteBuf, T> codec) {
        this.type = new CustomPacketPayload.Type<>(id);
        this.version = version;
        this.codec = codec.map(this::message, Message::value);
    }

    public record Message<T>(Type<Message<T>> type, T value) implements CustomPacketPayload {}

    public final CustomPacketPayload.Type<Message<T>> type() {
        return type;
    }

    public final Message<T> message(T value) {
        return new Message<>(type, value);
    }

    public static final class Clientbound<T> extends PlayChannel<T> {
        private final boolean optional;
        private volatile IPayloadHandler<Message<T>> receiver = (packet, context) -> {
            throw new IllegalStateException("No client handler registered for " + packet.type().id());
        };

        public Clientbound(ResourceLocation id, String version, StreamCodec<FriendlyByteBuf, T> codec, boolean optional) {
            super(id, version, codec);
            this.optional = optional;
        }

        public void receive(IPayloadHandler<Message<T>> receiver) {
            this.receiver = receiver;
        }

        public void register(IEventBus bus) {
            bus.addListener((RegisterPayloadHandlersEvent event) -> {
                var registrar = event.registrar(super.version);
                (optional ? registrar.optional() : registrar).playToClient(type(), super.codec,
                        (packet, context) -> receiver.handle(packet, context));
            });
        }

        public boolean supportedBy(ServerPlayer player) {
            var listener = player.connection;
            return listener != null && listener.isAcceptingMessages() && listener.hasChannel(type());
        }

        public void send(ServerPlayer player, T value) {
            PacketDistributor.sendToPlayer(player, message(value));
        }

        public void sendTracking(Entity entity, T value) {
            PacketDistributor.sendToPlayersTrackingEntity(entity, message(value));
        }
    }

    public static final class Serverbound<T> extends PlayChannel<T> {
        public Serverbound(ResourceLocation id, String version, StreamCodec<FriendlyByteBuf, T> codec) {
            super(id, version, codec);
        }

        public void register(IEventBus bus, BiConsumer<ServerPlayer, T> receiver) {
            bus.addListener((RegisterPayloadHandlersEvent event) ->
                    event.registrar(super.version).playToServer(type(), super.codec, (packet, context) -> {
                        if (context.player() instanceof ServerPlayer player && player.connection == context.listener()
                                && player.connection.isAcceptingMessages()) receiver.accept(player, packet.value());
                    }));
        }
    }
}
