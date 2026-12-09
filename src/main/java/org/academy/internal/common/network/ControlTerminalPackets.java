package org.academy.internal.common.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.academy.AcademyCraft;
import org.academy.internal.server.terminal.ControlTerminal;

import java.util.List;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class ControlTerminalPackets {
    private ControlTerminalPackets() {}

    public enum Action { OPEN, LEFT, RIGHT, CONFIGURE, REMOVE, TELEPORT, FOLLOW, ADD_FACTION, DELETE_FACTION, RESET }
    public enum Mode { DIMENSION_TIME, ENTITY_TIME, AI, REMOVE, TELEPORT }
    public enum Ai { STUPOR, IMPRESSION, MISIDENTIFICATION, FACTION, RELEASE }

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
                        String faction, List<String> factions, List<Identifier> dimensions,
                        Identifier dimension, double rate, double x, double y, double z, boolean open)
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
            buf.writeCollection(value.factions, (output, name) -> output.writeUtf(name, 32));
            buf.writeCollection(value.dimensions, FriendlyByteBuf::writeIdentifier);
            buf.writeIdentifier(value.dimension);
            buf.writeDouble(value.rate);
            buf.writeDouble(value.x);
            buf.writeDouble(value.y);
            buf.writeDouble(value.z);
            buf.writeBoolean(value.open);
        }, buf -> new State(buf.readEnum(Mode.class), buf.readEnum(Ai.class), buf.readVarInt(), buf.readVarInt(),
                buf.readBoolean(), buf.readBoolean(), buf.readBoolean(), buf.readUtf(32), buf.readList(input -> input.readUtf(32)),
                buf.readList(FriendlyByteBuf::readIdentifier), buf.readIdentifier(), buf.readDouble(),
                buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readBoolean()));

        @Override public Type<State> type() { return TYPE; }
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("2").playToServer(Request.TYPE, Request.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player) ControlTerminal.handle(player, packet);
        }).playToClient(State.TYPE, State.CODEC);
    }
}
