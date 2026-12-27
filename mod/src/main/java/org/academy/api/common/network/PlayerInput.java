package org.academy.api.common.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.academy.AcademyCraft;
import org.jspecify.annotations.Nullable;

@EventBusSubscriber
public record PlayerInput(boolean forward, boolean backward, boolean left, boolean right,
                          boolean jump, boolean shift, boolean sprint) implements CustomPacketPayload {
    public static final Type<PlayerInput> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(AcademyCraft.MOD_ID, "player_input"));
    public static final PlayerInput EMPTY = new PlayerInput(false, false, false, false, false, false, false);
    public static final StreamCodec<ByteBuf, PlayerInput> STREAM_CODEC = ByteBufCodecs.BYTE.map(
            bits -> new PlayerInput((bits & 1) != 0, (bits & 2) != 0, (bits & 4) != 0, (bits & 8) != 0,
                    (bits & 16) != 0, (bits & 32) != 0, (bits & 64) != 0),
            input -> (byte) ((input.forward ? 1 : 0) | (input.backward ? 2 : 0)
                    | (input.left ? 4 : 0) | (input.right ? 8 : 0) | (input.jump ? 16 : 0)
                    | (input.shift ? 32 : 0) | (input.sprint ? 64 : 0))
    );

    @Override
    public Type<PlayerInput> type() {
        return TYPE;
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(TYPE, STREAM_CODEC, (input, context) -> {
            if (context.player() instanceof Source source) source.academy$updatePlayerInput(input);
        });
    }

    public static PlayerInput from(Player player) {
        if (player instanceof Source source) {
            var synchronizedInput = source.academy$lastPlayerInput();
            if (synchronizedInput != null) return synchronizedInput;
        }
        return new PlayerInput(player.zza > 0, player.zza < 0, player.xxa > 0, player.xxa < 0,
                player.jumping, player.isShiftKeyDown(), player.isSprinting());
    }

    public interface Source {
        @Nullable PlayerInput academy$lastPlayerInput();

        void academy$updatePlayerInput(PlayerInput input);
    }
}
