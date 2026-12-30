package org.academy.internal.client.validation;

import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerPlayer;

import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

final class PrecisionSmokeSupport {
    private PrecisionSmokeSupport() {
    }

    static void enableFlight(ServerPlayer player) {
        player.getAbilities().mayfly = true;
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
    }

    static UUID playerId(Minecraft client) {
        return Objects.requireNonNull(client.player, "Precision smoke player missing").getUUID();
    }

    static <T> CompletableFuture<T> server(Function<ServerPlayer, T> action) {
        var client = Minecraft.getInstance();
        var id = playerId(client);
        var server = Objects.requireNonNull(client.getSingleplayerServer(), "Precision smoke server missing");
        var result = new CompletableFuture<T>();
        server.execute(() -> {
            try {
                var player = Objects.requireNonNull(server.getPlayerList().getPlayer(id), "Precision smoke player left");
                result.complete(action.apply(player));
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        });
        return result;
    }
}
