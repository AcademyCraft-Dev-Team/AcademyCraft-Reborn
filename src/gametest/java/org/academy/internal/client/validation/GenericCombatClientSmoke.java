package org.academy.internal.client.validation;

import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.AcademyCraft;
import org.academy.internal.server.entity.gametest.GenericCombatGameTests;
import org.jspecify.annotations.Nullable;

import java.nio.file.Files;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/** Executes the same generic combat regression inside a real integrated client/server session. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class GenericCombatClientSmoke {
    private static CompletableFuture<Void> pending;
    private static boolean finished;
    private static int ticks;

    private GenericCombatClientSmoke() {}

    @SubscribeEvent public static void tick(ClientTickEvent.Post ignored) {
        if (!Boolean.getBoolean("academy.genericCombatSmoke") || finished) return;
        var client = Minecraft.getInstance();
        var server = client.getSingleplayerServer();
        if (client.player == null || client.level == null || server == null) return;
        if (++ticks < 60) return;
        try {
            if (pending == null) {
                client.options.pauseOnLostFocus = false;
                var playerId = client.player.getUUID();
                pending = CompletableFuture.runAsync(() -> {
                    var player = Objects.requireNonNull(server.getPlayerList().getPlayer(playerId), "Fixture player left the server");
                    var origin = player.blockPosition().above(12);
                    GenericCombatGameTests.verify(player.level(), origin, true);
                }, server);
            }
            if (!pending.isDone()) return;
            pending.join();
            finish(client, null);
        } catch (Throwable failure) { finish(client, failure); }
    }

    private static void finish(Minecraft client, @Nullable Throwable failure) {
        finished = true;
        try {
            var result = failure == null ? "PASSED\n" : "FAILED\n" + failure;
            Files.writeString(client.gameDirectory.toPath().resolve("generic-combat-result.txt"), result);
        } catch (Exception writeFailure) { AcademyCraft.LOGGER.error("GENERIC_COMBAT_REPORT_FAILED", writeFailure); }
        if (failure == null) AcademyCraft.LOGGER.info("GENERIC_COMBAT_CLIENT_PASSED");
        else AcademyCraft.LOGGER.error("GENERIC_COMBAT_CLIENT_FAILED", failure);
        client.stop();
    }
}
