package org.academy.internal.client.time;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.academy.api.server.time.TemporalAccumulator;
import org.academy.internal.common.network.TemporalClockState;
import org.jspecify.annotations.Nullable;

public final class TemporalClientClocks {
    private static final int MAX_LOGICAL_TICKS = 8;
    private static final TemporalAccumulator DIMENSION_TICKS = new TemporalAccumulator();
    private static final TemporalAccumulator SERVER_TICKS = new TemporalAccumulator();
    private static @Nullable ClientLevel level;
    private static double dimensionRate = 1.0D;
    private static double serverRate = 1.0D;
    private static double clientRate = 1.0D;
    private static long serverTime;
    private static @Nullable FrameClock frameClock;

    private TemporalClientClocks() {}

    public static void receive(ClientLevel current, TemporalClockState packet) {
        if (!current.dimension().identifier().equals(packet.dimension())) return;
        level = current;
        if (dimensionRate != packet.dimensionRate()) DIMENSION_TICKS.reset();
        if (serverRate != packet.serverRate()) SERVER_TICKS.reset();
        dimensionRate = packet.dimensionRate();
        serverRate = packet.serverRate();
        clientRate = packet.clientRate();
        ((ClientLevel.ClientLevelData) current.getLevelData()).setGameTime(packet.dimensionTime());
        serverTime = packet.serverTime();
        current.clockManager().tick(serverTime);
    }

    public static void unload(ClientLevel current) {
        if (current != level) return;
        level = null;
        DIMENSION_TICKS.reset();
        SERVER_TICKS.reset();
        dimensionRate = serverRate = clientRate = 1.0D;
        frameClock = null;
    }

    public static boolean synchronizeServerCursor(ClientLevel current, long time) {
        serverTime = time;
        return current == level;
    }

    public static int dimensionTicks(ClientLevel current) {
        return current == level ? DIMENSION_TICKS.advance(dimensionRate, MAX_LOGICAL_TICKS) : 1;
    }

    public static long advanceServerCursor(ClientLevel current, long vanillaTime) {
        if (current != level) return serverTime = vanillaTime;
        return serverTime += SERVER_TICKS.advance(serverRate, MAX_LOGICAL_TICKS);
    }

    public static void beginFrame(Minecraft minecraft, DeltaTracker tracker, boolean advanceGameTime) {
        var current = minecraft.level;
        if (current == null || current != level || clientRate == 1.0D) return;
        boolean frozen = !advanceGameTime || minecraft.isPaused() || !current.tickRateManager().runsNormally();
        frameClock = new FrameClock(tracker, clientRate, frozen);
    }

    public static void endFrame() {
        frameClock = null;
    }

    public static DeltaTracker frameTracker(DeltaTracker vanilla) {
        return frameClock == null ? vanilla : frameClock;
    }

    public static DeltaTracker simulationTracker(DeltaTracker tracker) {
        return tracker instanceof FrameClock clock ? clock.vanilla() : tracker;
    }

    record FrameClock(DeltaTracker vanilla, double rate, boolean frozen) implements DeltaTracker {
        @Override
        public float getGameTimeDeltaTicks() {
            return frozen ? 0.0F : (float) (Math.max(0.0F, vanilla.getGameTimeDeltaTicks()) * rate);
        }

        @Override
        public float getGameTimeDeltaPartialTick(boolean ignoreFrozenGame) {
            // This is a fraction between simulation keyframes, not an elapsed-time delta.
            return vanilla.getGameTimeDeltaPartialTick(ignoreFrozenGame);
        }

        @Override
        public float getRealtimeDeltaTicks() {
            return vanilla.getRealtimeDeltaTicks();
        }
    }
}
