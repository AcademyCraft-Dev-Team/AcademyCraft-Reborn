package org.academy.internal.common.network;

import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import org.academy.AcademyCraft;
import org.academy.api.server.time.TemporalTimeline;
import org.academy.internal.server.terminal.ControlTerminal;
import org.jspecify.annotations.Nullable;
import org.misaka.api.common.network.PlayChannel;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;

public final class ControlTerminalPackets {
    private ControlTerminalPackets() {
    }

    public static void register(IEventBus bus) {
        Request.CHANNEL.register(bus, ControlTerminal::handle);
        RewindRequest.CHANNEL.register(bus, ControlTerminal::handle);
        State.CHANNEL.register(bus);
        RewindState.CHANNEL.register(bus);
    }

    private static <T> void writeList(FriendlyByteBuf buffer, List<T> values,
                                      BiConsumer<FriendlyByteBuf, T> writer) {
        buffer.writeVarInt(values.size());
        for (var value : values) writer.accept(buffer, value);
    }

    private static <T> List<T> readList(FriendlyByteBuf buffer, Function<FriendlyByteBuf, T> reader) {
        int size = buffer.readVarInt();
        if (size < 0 || size > 65536 || size > buffer.readableBytes())
            throw new DecoderException("Invalid terminal list length");
        var result = new ArrayList<T>(size);
        for (int i = 0; i < size; i++) result.add(reader.apply(buffer));
        return List.copyOf(result);
    }

    public enum Action {OPEN, LEFT, RIGHT, CONFIGURE, REMOVE, TELEPORT, FOLLOW, ADD_FACTION, DELETE_FACTION, RESET}

    public enum Mode {DIMENSION_TIME, ENTITY_TIME, AI, REMOVE, TELEPORT, REWIND}

    public enum Ai {STUPOR, IMPRESSION, MISIDENTIFICATION, FACTION, RELEASE}

    public enum Scope {ENTITY, SPHERE, DIMENSION}

    public enum Operation {STATUS, APPLY, SELECT, RECORD, REWIND, PAUSE, RESUME, CLOSE}

    public enum Result {
        NONE, SAVED, RECORDING, REWINDING, PAUSED, RESUMED, CLOSED, INVALID, MISSING, IMMUNE,
        CONFLICT, UNAVAILABLE, EMPTY
    }

    public record Options(Scope scope, TemporalTimeline.Profile profile, int radius, int ticks, double speed) {
        public static final Options DEFAULT = new Options(Scope.ENTITY, TemporalTimeline.Profile.MOTION, 8, 100, 1);

        private static Options read(FriendlyByteBuf buf) {
            return new Options(Scope.values()[buf.readVarInt()], TemporalTimeline.Profile.values()[buf.readVarInt()],
                    buf.readVarInt(), buf.readVarInt(), buf.readDouble());
        }

        public boolean valid() {
            return radius >= 1 && radius <= TemporalTimeline.MAX_RADIUS && ticks >= 1 && ticks <= TemporalTimeline.MAX_TICKS
                    && speed >= TemporalTimeline.MIN_SPEED && speed <= TemporalTimeline.MAX_SPEED;
        }

        private void write(FriendlyByteBuf buf) {
            buf.writeVarInt(scope.ordinal());
            buf.writeVarInt(profile.ordinal());
            buf.writeVarInt(radius);
            buf.writeVarInt(ticks);
            buf.writeDouble(speed);
        }
    }

    public record RewindRequest(Operation operation, Options options, @Nullable UUID id) {
        public static final StreamCodec<FriendlyByteBuf, RewindRequest> CODEC = StreamCodec.of((buf, value) -> {
            buf.writeVarInt(value.operation.ordinal());
            value.options.write(buf);
            buf.writeNullable(value.id, (out, id) -> out.writeUUID(id));
        }, buf -> new RewindRequest(Operation.values()[buf.readVarInt()], Options.read(buf),
                buf.readNullable(in -> in.readUUID())));

        public static final PlayChannel.Serverbound<RewindRequest> CHANNEL =
                new PlayChannel.Serverbound<>(AcademyCraft.academy("control_terminal_rewind"), "3", CODEC);
    }

    public record Timeline(UUID id, Scope scope, String subject, TemporalTimeline.Profile profile,
                           TemporalTimeline.Mode mode, int available, int skipped) {
    }

    public record RewindState(Options options, @Nullable UUID selected, List<Timeline> timelines, Result result) {
        public static final StreamCodec<FriendlyByteBuf, RewindState> CODEC = StreamCodec.of((buf, value) -> {
            value.options.write(buf);
            buf.writeNullable(value.selected, (out, id) -> out.writeUUID(id));
            writeList(buf, value.timelines, (out, line) -> {
                out.writeUUID(line.id);
                out.writeVarInt(line.scope.ordinal());
                out.writeUtf(line.subject, 80);
                out.writeVarInt(line.profile.ordinal());
                out.writeVarInt(line.mode.ordinal());
                out.writeVarInt(line.available);
                out.writeVarInt(line.skipped);
            });
            buf.writeVarInt(value.result.ordinal());
        }, buf -> new RewindState(Options.read(buf), buf.readNullable(in -> in.readUUID()),
                readList(buf, in -> new Timeline(in.readUUID(), Scope.values()[in.readVarInt()], in.readUtf(80),
                        TemporalTimeline.Profile.values()[in.readVarInt()], TemporalTimeline.Mode.values()[in.readVarInt()],
                        in.readVarInt(), in.readVarInt())), Result.values()[buf.readVarInt()]));

        public static final PlayChannel.Clientbound<RewindState> CHANNEL =
                new PlayChannel.Clientbound<>(AcademyCraft.academy("control_terminal_rewind_state"), "3", CODEC, false);
    }

    public record Request(Action action, Mode mode, Ai ai, int step, boolean drops, boolean group,
                          boolean bypassProtection,
                          String faction, String target, String dimension, double x, double y, double z) {
        public static final StreamCodec<FriendlyByteBuf, Request> CODEC = StreamCodec.of((buf, value) -> {
            buf.writeVarInt(value.action.ordinal());
            buf.writeVarInt(value.mode.ordinal());
            buf.writeVarInt(value.ai.ordinal());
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
        }, buf -> new Request(Action.values()[buf.readVarInt()], Mode.values()[buf.readVarInt()],
                Ai.values()[buf.readVarInt()],
                buf.readVarInt(), buf.readBoolean(), buf.readBoolean(), buf.readBoolean(), buf.readUtf(32), buf.readUtf(80),
                buf.readUtf(256), buf.readDouble(), buf.readDouble(), buf.readDouble()));
        public static final PlayChannel.Serverbound<Request> CHANNEL =
                new PlayChannel.Serverbound<>(AcademyCraft.academy("control_terminal_request"), "3", CODEC);

        public Request(Action action, Mode mode, Ai ai, int step, boolean drops, boolean group,
                       String faction, String target, String dimension, double x, double y, double z) {
            this(action, mode, ai, step, drops, group, false, faction, target, dimension, x, y, z);
        }

        public static Request click(Action action) {
            return new Request(action, Mode.DIMENSION_TIME, Ai.STUPOR, 10, true, false, "", "", "", 0, 0, 0);
        }
    }

    public record State(Mode mode, Ai ai, int dimensionStep, int entityStep, boolean drops, boolean group,
                        boolean bypassProtection,
                        String faction, List<String> factions, List<Identifier> dimensions,
                        Identifier dimension, double rate, double x, double y, double z, boolean open) {
        public static final StreamCodec<FriendlyByteBuf, State> CODEC = StreamCodec.of((buf, value) -> {
            buf.writeVarInt(value.mode.ordinal());
            buf.writeVarInt(value.ai.ordinal());
            buf.writeVarInt(value.dimensionStep);
            buf.writeVarInt(value.entityStep);
            buf.writeBoolean(value.drops);
            buf.writeBoolean(value.group);
            buf.writeBoolean(value.bypassProtection);
            buf.writeUtf(value.faction, 32);
            writeList(buf, value.factions, (output, name) -> output.writeUtf(name, 32));
            writeList(buf, value.dimensions, FriendlyByteBuf::writeIdentifier);
            buf.writeIdentifier(value.dimension);
            buf.writeDouble(value.rate);
            buf.writeDouble(value.x);
            buf.writeDouble(value.y);
            buf.writeDouble(value.z);
            buf.writeBoolean(value.open);
        }, buf -> new State(Mode.values()[buf.readVarInt()], Ai.values()[buf.readVarInt()], buf.readVarInt(), buf.readVarInt(),
                buf.readBoolean(), buf.readBoolean(), buf.readBoolean(), buf.readUtf(32), readList(buf, input -> input.readUtf(32)),
                readList(buf, FriendlyByteBuf::readIdentifier), buf.readIdentifier(), buf.readDouble(),
                buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readBoolean()));

        public static final PlayChannel.Clientbound<State> CHANNEL =
                new PlayChannel.Clientbound<>(AcademyCraft.academy("control_terminal_state"), "3", CODEC, false);
    }
}
