package org.academy.desktop.grapheditor.preview;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.neoforge.client.gui.LoadingErrorScreen;
import org.academy.api.client.render.vfxgraph.GraphEffect;
import org.academy.api.client.render.vfxgraph.arc.ArcBuffer;

import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

final class SmokeClient {
    private SmokeClient() {
    }

    static void proceedToMainMenu(Minecraft mc) {
        if (mc.gui.screen() instanceof LoadingErrorScreen warning) {
            for (var widget : warning.children()) {
                if (widget instanceof Button button
                        && button.getMessage().getString().equals("Proceed to main menu")) {
                    button.onPress(new MouseButtonEvent(0, 0,
                            new MouseButtonInfo(0, 0)));
                    break;
                }
            }
        }
    }

    static LocalPlayer getPlayer() {
        return Objects.requireNonNull(Minecraft.getInstance().player, "Smoke fixture requires a local player");
    }

    static ClientLevel getLevel() {
        return Objects.requireNonNull(Minecraft.getInstance().level, "Smoke fixture requires a client level");
    }

    static IntegratedServer getServer() {
        return Objects.requireNonNull(Minecraft.getInstance().getSingleplayerServer(), "Smoke fixture requires an integrated server");
    }

    static void onServer(Consumer<ServerPlayer> task) {
        var id = getPlayer().getUUID();
        var server = getServer();
        server.execute(() -> task.accept(requirePlayer(server, id)));
    }

    static void onServer(Consumer<ServerPlayer> task, Consumer<Throwable> onFailure) {
        var id = getPlayer().getUUID();
        var server = getServer();
        execute(server, () -> task.accept(requirePlayer(server, id)), onFailure);
    }

    static void onServer(Runnable task, Consumer<Throwable> onFailure) {
        execute(getServer(), task, onFailure);
    }

    private static void execute(IntegratedServer server, Runnable task, Consumer<Throwable> onFailure) {
        server.execute(() -> {
            try {
                task.run();
            } catch (Throwable error) {
                onFailure.accept(error);
            }
        });
    }

    static ServerPlayer requirePlayer(IntegratedServer server, UUID id) {
        var player = server.getPlayerList().getPlayer(id);
        if (player == null) throw new IllegalStateException("Smoke player disconnected: " + id);
        return player;
    }

    static void setMaxHealth(LivingEntity target, double value) {
        var attribute = target.getAttribute(Attributes.MAX_HEALTH);
        if (attribute == null) throw new IllegalStateException("Missing max health on " + target.getType());
        attribute.setBaseValue(value);
    }

    static ArcBuffer requireArcs(GraphEffect effect) {
        return Objects.requireNonNull(effect.arcBuffer(), "Smoke fixture requires a graph with an arc buffer");
    }
}
