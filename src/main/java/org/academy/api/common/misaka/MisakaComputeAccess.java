package org.academy.api.common.misaka;

import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;

/**
 * Runtime façade for Misaka compute budgets and ACTUAL-mode spending.
 * Production impl is installed from server bootstrap; default is {@link NoopMisakaComputeAccess}.
 */
public interface MisakaComputeAccess {
    int WINDOW_TICKS = 20;
    UUID NO_NETWORK = new UUID(0L, 0L);
    AtomicReference<@Nullable MisakaComputeAccess> INSTALLED = new AtomicReference<>();
    AtomicReference<@Nullable MisakaComputeAccess> TESTING_OVERRIDE = new AtomicReference<>();

    static MisakaComputeAccess get() {
        var override = TESTING_OVERRIDE.get();
        if (override != null) {
            return override;
        }
        var installed = INSTALLED.get();
        return installed != null ? installed : NoopMisakaComputeAccess.INSTANCE;
    }

    static void install(@Nullable MisakaComputeAccess access) {
        INSTALLED.set(access);
    }

    static void testingInstall(@Nullable MisakaComputeAccess access) {
        TESTING_OVERRIDE.set(access);
    }

    /**
     * Spend from this player's ACTUAL pool for {@code deviceId}.
     *
     * @param mskPerSecond desired rate; converted to per-tick internally
     * @return provisional MSk granted this tick (0 on reject). Other requests can still
     * redistribute this grant. Use {@link MisakaComputeDevice.Builder#onFinalGrant(BiConsumer)} for billing.
     */
    float consumeRate(ServerPlayer player, Identifier deviceId, float mskPerSecond);

    /**
     * Server thread only. Read network supply and this player's device allocation, without
     * opening a window, changing the selected network or making a compute request.
     */
    default Snapshot snapshot(ServerPlayer player, UUID network, Identifier deviceId) {
        return Snapshot.DENIED;
    }

    /** Server thread only. Checks service coverage, ACCESS and the normal switch cooldown.
     * The new network funds the next settlement; switching does not refill a live window. */
    default boolean trySelectNetwork(ServerPlayer player, UUID network) {
        return false;
    }

    /**
     * All rates are MSk/s. The selected network can differ from the network funding the
     * current window. Budget and device share are zero on a mismatched funding network.
     * A missing network uses {@link MisakaComputeAccess#NO_NETWORK}. Revision identifies the open allocation,
     * including mid-window reconfigurations; it is local to this running server.
     */
    record Snapshot(UUID selectedNetwork, UUID budgetNetwork, long revision, boolean access,
                    boolean admin, boolean integrated, boolean controllerActive, int active,
                    int total, int starving, int incapacitated, int uncovered, float supply,
                    int playerPercent, float budget, int devicePercent) {
        public static final Snapshot DENIED = new Snapshot(NO_NETWORK, NO_NETWORK, 0L,
                false, false, false, false, 0, 0, 0, 0, 0, 0, 0, 0, 0);
    }

    /** Final ACTUAL grant in MSk, not a rate. The window ending at tick 20 includes ticks 1..20. */
    record FinalGrant(UUID network, long revision, int tick, float msk) {
        public int window() {
            return Math.floorDiv(tick - 1, WINDOW_TICKS);
        }
    }

    /** Player budget MSk/s for the current settle window (0 if none). */
    float playerBudgetMskPerSecond(ServerPlayer player);

    /** Effective allocation percent for a present device (0 if absent / unallocated). */
    int effectivePercent(ServerPlayer player, Identifier deviceId);

    /** Last remembered percent (persisted); 0 if never set. */
    int lastPercent(ServerPlayer player, Identifier deviceId);

    /** Free percent slots among present effective allocations (0..100). */
    int remainingPercentSlots(ServerPlayer player);

    /** MSk → CP ratio used by FORCE devices that convert compute. */
    float cpPerMsk(MinecraftServer server);

    static float consumeRateStatic(ServerPlayer player, Identifier deviceId, float mskPerSecond) {
        return get().consumeRate(player, deviceId, mskPerSecond);
    }

    static float cpPerMskStatic(MinecraftServer server) {
        return get().cpPerMsk(server);
    }
}
