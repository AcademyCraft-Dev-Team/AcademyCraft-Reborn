package org.academy.internal.client.ability.teleport;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Util;
import net.minecraft.world.level.Level;
import org.academy.internal.client.gui.screen.ChunkLeapLoadingScreen;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapPackets;
import org.jspecify.annotations.Nullable;

import static org.academy.api.server.ability.WorldBlockTargets.hasChunkAt;

/** One carrier, one ordered travel notification, at most one matching dimension change. */
public final class ChunkLeapTransition {
    private static final long ENTER_MS = 95;
    private static final long EXIT_MS = 155;
    private static final long MAX_HOLD_MS = 3500;
    private static @Nullable Identifier destination;
    private static boolean awaitingRespawn;
    private static boolean awaitingTerrain;
    private static long startedAt;
    private static long revealAt;

    private ChunkLeapTransition() {}

    public static void travel(ChunkLeapPackets.TravelPacket packet) {
        if (packet.phase() == ChunkLeapPackets.TravelPacket.Phase.TERRAIN_SENT) {
            if (packet.destination().equals(destination)) awaitingTerrain = false;
            return;
        }
        if (packet.phase() == ChunkLeapPackets.TravelPacket.Phase.CANCEL) {
            if (packet.destination().equals(destination)) clear();
            return;
        }
        var client = Minecraft.getInstance();
        clear();
        if (client.level == null || client.player == null) return;
        boolean crossing = !client.level.dimension().identifier().equals(packet.destination());
        if (crossing && !ChunkLeapClientConfig.seamlessTransition()) return;
        if (!ChunkLeapBlur.capture()) return;
        destination = packet.destination();
        awaitingRespawn = crossing;
        awaitingTerrain = packet.phase() == ChunkLeapPackets.TravelPacket.Phase.BEGIN_SWAP;
        startedAt = Util.getMillis();
        revealAt = Long.MIN_VALUE;
    }

    public static boolean consume(@Nullable ResourceKey<Level> to, @Nullable ResourceKey<Level> from) {
        if (!awaitingRespawn) return false;
        awaitingRespawn = false;
        if (to != null && from != null && !to.equals(from) && to.identifier().equals(destination)
                && withinWindow(startedAt, Util.getMillis(), MAX_HOLD_MS)) return true;
        clear();
        return false;
    }

    public static boolean active() {
        return destination != null;
    }

    public static void render() {
        var target = destination;
        if (target == null) return;
        var client = Minecraft.getInstance();
        var now = Util.getMillis();
        if (client.level == null || client.player == null || !withinWindow(startedAt, now, MAX_HOLD_MS + EXIT_MS)) {
            clear();
            return;
        }
        boolean ready = !awaitingRespawn && !awaitingTerrain && target.equals(client.level.dimension().identifier())
                && !(client.gui.screen() instanceof ChunkLeapLoadingScreen)
                && hasChunkAt(client.level, client.player.blockPosition());
        if (revealAt == Long.MIN_VALUE && (ready || now - startedAt >= MAX_HOLD_MS)) {
            revealAt = Math.max(now, startedAt + ENTER_MS);
        }
        var frame = frame(now - startedAt, revealAt == Long.MIN_VALUE ? -1 : now - revealAt);
        if (frame.reveal >= 1 && frame.strength <= 0) clear();
        else ChunkLeapBlur.draw(frame.strength, frame.reveal, (now - startedAt) * 0.001f);
    }

    static Frame frame(long elapsed, long revealing) {
        float rise = Math.clamp(elapsed / (float) ENTER_MS, 0, 1);
        float fade = Math.clamp(revealing / (float) EXIT_MS, 0, 1);
        float reveal = Math.min(1, fade * 2);
        return new Frame(rise * (1 - fade * fade), reveal * reveal * (3 - 2 * reveal));
    }

    record Frame(float strength, float reveal) {}

    public static void clear() {
        if (destination != null) ChunkLeapBlur.release();
        destination = null;
        awaitingRespawn = false;
        awaitingTerrain = false;
    }

    static boolean withinWindow(long requestedAt, long now, long windowMillis) {
        if (requestedAt == Long.MIN_VALUE) return false;
        return now < requestedAt || now - requestedAt <= windowMillis;
    }
}
