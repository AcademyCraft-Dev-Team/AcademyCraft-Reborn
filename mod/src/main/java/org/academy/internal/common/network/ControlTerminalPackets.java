package org.academy.internal.common.network;

import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.time.TemporalTimeline;
import org.academy.internal.client.terminal.ControlTerminalClient;
import org.academy.internal.server.terminal.ControlTerminal;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;

@EventBusSubscriber
public final class ControlTerminalPackets {
    private ControlTerminalPackets() {}

    public enum Action { OPEN, LEFT, RIGHT, CONFIGURE, REMOVE, TELEPORT, FOLLOW, ADD_FACTION, DELETE_FACTION, RESET }
    public enum Mode { DIMENSION_TIME, ENTITY_TIME, AI, REMOVE, TELEPORT, REWIND }
    public enum Ai { STUPOR, IMPRESSION, MISIDENTIFICATION, FACTION, RELEASE }

    public enum Scope { ENTITY, SPHERE, DIMENSION }
    public enum Operation { STATUS, APPLY, SELECT, RECORD, REWIND, PAUSE, RESUME, CLOSE }
    public enum Result { NONE, SAVED, RECORDING, REWINDING, PAUSED, RESUMED, CLOSED, INVALID, MISSING, IMMUNE,
        CONFLICT, UNAVAILABLE, EMPTY }

    public record Options(Scope scope, TemporalTimeline.Profile profile, int radius, int ticks, double speed) {
        public static final Options DEFAULT = new Options(Scope.ENTITY, TemporalTimeline.Profile.MOTION, 8, 100, 1);

        public boolean valid() {
            return radius >= 1 && radius <= TemporalTimeline.MAX_RADIUS && ticks >= 1 && ticks <= TemporalTimeline.MAX_TICKS
                    && speed >= TemporalTimeline.MIN_SPEED && speed <= TemporalTimeline.MAX_SPEED;
        }

        private void write(FriendlyByteBuf buf) {
            buf.writeEnum(scope);
            buf.writeEnum(profile);
            buf.writeVarInt(radius);
            buf.writeVarInt(ticks);
            buf.writeDouble(speed);
        }

        private static Options read(FriendlyByteBuf buf) {
            return new Options(buf.readEnum(Scope.class), buf.readEnum(TemporalTimeline.Profile.class),
                    buf.readVarInt(), buf.readVarInt(), buf.readDouble());
        }
    }

    public record RewindRequest(Operation operation, Options options, @Nullable UUID id) implements CustomPacketPayload {
        public static final Type<RewindRequest> TYPE = new Type<>(AcademyCraft.academy("control_terminal_rewind"));
        public static final StreamCodec<FriendlyByteBuf, RewindRequest> CODEC = StreamCodec.of((buf, value) -> {
            buf.writeEnum(value.operation);
            value.options.write(buf);
            buf.writeNullable(value.id, (out, id) -> out.writeUUID(id));
        }, buf -> new RewindRequest(buf.readEnum(Operation.class), Options.read(buf),
                buf.readNullable(in -> in.readUUID())));

        @Override public Type<RewindRequest> type() { return TYPE; }
    }

    public record Timeline(UUID id, Scope scope, String subject, TemporalTimeline.Profile profile,
                           TemporalTimeline.Mode mode, int available, int skipped) {}

    public record RewindState(Options options, @Nullable UUID selected, List<Timeline> timelines, Result result)
            implements CustomPacketPayload {
        public static final Type<RewindState> TYPE = new Type<>(AcademyCraft.academy("control_terminal_rewind_state"));
        public static final StreamCodec<FriendlyByteBuf, RewindState> CODEC = StreamCodec.of((buf, value) -> {
            value.options.write(buf);
            buf.writeNullable(value.selected, (out, id) -> out.writeUUID(id));
            writeList(buf, value.timelines, (out, line) -> {
                out.writeUUID(line.id);
                out.writeEnum(line.scope);
                out.writeUtf(line.subject, 80);
                out.writeEnum(line.profile);
                out.writeEnum(line.mode);
                out.writeVarInt(line.available);
                out.writeVarInt(line.skipped);
            });
            buf.writeEnum(value.result);
        }, buf -> new RewindState(Options.read(buf), buf.readNullable(in -> in.readUUID()),
                readList(buf, in -> new Timeline(in.readUUID(), in.readEnum(Scope.class), in.readUtf(80),
                        in.readEnum(TemporalTimeline.Profile.class), in.readEnum(TemporalTimeline.Mode.class),
                        in.readVarInt(), in.readVarInt())), buf.readEnum(Result.class)));

        @Override public Type<RewindState> type() { return TYPE; }
    }

    public record Request(Action action, Mode mode, Ai ai, int step, boolean drops, boolean group, boolean bypassProtection,
                          String faction, String target, String dimension, double x, double y, double z)
            implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(AcademyCraft.academy("control_terminal_request"));
        public static final StreamCodec<FriendlyByteBuf, Request> CODEC = StreamCodec.of((buf, value) -> {
            buf.writeEnum(value.action);
            buf.writeEnum(value.mode);
            buf.writeEnum(value.ai);
            buf.writeVarInt(value.step);
            buf.writeBoolean(value.drops);
            buf.writeBoolean(value.group);
            buf.writeBoolean(value.bypassProtection);
            buf.writeUtf(value.faction, 32);
            buf.writeUtf(value.target, 80);
            buf.writeUtf(value.dimension, 256);
            buf.writeDouble(value.x);
            buf.writeDouble(value.y);
            buf.writeDouble(value.z);
        }, buf -> new Request(buf.readEnum(Action.class), buf.readEnum(Mode.class), buf.readEnum(Ai.class),
                buf.readVarInt(), buf.readBoolean(), buf.readBoolean(), buf.readBoolean(), buf.readUtf(32), buf.readUtf(80),
                buf.readUtf(256), buf.readDouble(), buf.readDouble(), buf.readDouble()));

        public Request(Action action, Mode mode, Ai ai, int step, boolean drops, boolean group,
                       String faction, String target, String dimension, double x, double y, double z) {
            this(action, mode, ai, step, drops, group, false, faction, target, dimension, x, y, z);
        }

        public static Request click(Action action) {
            return new Request(action, Mode.DIMENSION_TIME, Ai.STUPOR, 10, true, false, "", "", "", 0, 0, 0);
        }

        @Override public Type<Request> type() { return TYPE; }
    }

    public record State(Mode mode, Ai ai, int dimensionStep, int entityStep, boolean drops, boolean group, boolean bypassProtection,
                        String faction, List<String> factions, List<ResourceLocation> dimensions,
                        ResourceLocation dimension, double rate, double x, double y, double z, boolean open)
            implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(AcademyCraft.academy("control_terminal_state"));
        public static final StreamCodec<FriendlyByteBuf, State> CODEC = StreamCodec.of((buf, value) -> {
            buf.writeEnum(value.mode);
            buf.writeEnum(value.ai);
            buf.writeVarInt(value.dimensionStep);
            buf.writeVarInt(value.entityStep);
            buf.writeBoolean(value.drops);
            buf.writeBoolean(value.group);
            buf.writeBoolean(value.bypassProtection);
            buf.writeUtf(value.faction, 32);
            writeList(buf, value.factions, (output, name) -> output.writeUtf(name, 32));
            writeList(buf, value.dimensions, FriendlyByteBuf::writeResourceLocation);
            buf.writeResourceLocation(value.dimension);
            buf.writeDouble(value.rate);
            buf.writeDouble(value.x);
            buf.writeDouble(value.y);
            buf.writeDouble(value.z);
            buf.writeBoolean(value.open);
        }, buf -> new State(buf.readEnum(Mode.class), buf.readEnum(Ai.class), buf.readVarInt(), buf.readVarInt(),
                buf.readBoolean(), buf.readBoolean(), buf.readBoolean(), buf.readUtf(32), readList(buf, input -> input.readUtf(32)),
                readList(buf, FriendlyByteBuf::readResourceLocation), buf.readResourceLocation(), buf.readDouble(),
                buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readBoolean()));

        @Override public Type<State> type() { return TYPE; }
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("3").playToServer(Request.TYPE, Request.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player) ControlTerminal.handle(player, packet);
        }).playToServer(RewindRequest.TYPE, RewindRequest.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player) ControlTerminal.handle(player, packet);
        }).playToClient(State.TYPE, State.CODEC, (packet, context) -> ControlTerminalClient.handle(packet))
                .playToClient(RewindState.TYPE, RewindState.CODEC, (packet, context) -> ControlTerminalClient.handle(packet));
    }

    private static <T> void writeList(FriendlyByteBuf buffer, List<T> values,
                                      BiConsumer<FriendlyByteBuf, T> writer) {
        buffer.writeVarInt(values.size());
        for (var value : values) writer.accept(buffer, value);
    }

    private static <T> List<T> readList(FriendlyByteBuf buffer, Function<FriendlyByteBuf, T> reader) {
        int size = buffer.readVarInt();
        if (size < 0 || size > 65536 || size > buffer.readableBytes()) throw new DecoderException("Invalid terminal list length");
        var result = new ArrayList<T>(size);
        for (int i = 0; i < size; i++) result.add(reader.apply(buffer));
        return List.copyOf(result);
    }
}
