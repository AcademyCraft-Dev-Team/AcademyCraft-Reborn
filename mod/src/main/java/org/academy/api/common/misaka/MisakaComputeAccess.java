package org.academy.api.common.misaka;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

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

    float consumeRate(ServerPlayer player, ResourceLocation deviceId, float mskPerSecond);

    default Snapshot snapshot(ServerPlayer player, UUID network, ResourceLocation deviceId) {
        return Snapshot.DENIED;
    }

    default boolean trySelectNetwork(ServerPlayer player, UUID network) {
        return false;
    }

    record Snapshot(UUID selectedNetwork, UUID budgetNetwork, long revision, boolean access,
                    boolean admin, boolean integrated, boolean controllerActive, int active,
                    int total, int starving, int incapacitated, int uncovered, float supply,
                    int playerPercent, float budget, int devicePercent) {
        public static final Snapshot DENIED = new Snapshot(NO_NETWORK, NO_NETWORK, 0L,
                false, false, false, false, 0, 0, 0, 0, 0, 0, 0, 0, 0);
    }

    record FinalGrant(UUID network, long revision, int tick, float msk) {
        public int window() {
            return Math.floorDiv(tick - 1, WINDOW_TICKS);
        }
    }

    float playerBudgetMskPerSecond(ServerPlayer player);

    int effectivePercent(ServerPlayer player, ResourceLocation deviceId);

    int lastPercent(ServerPlayer player, ResourceLocation deviceId);

    int remainingPercentSlots(ServerPlayer player);

    float cpPerMsk(MinecraftServer server);

    static float consumeRateStatic(ServerPlayer player, ResourceLocation deviceId, float mskPerSecond) {
        return get().consumeRate(player, deviceId, mskPerSecond);
    }

    static float cpPerMskStatic(MinecraftServer server) {
        return get().cpPerMsk(server);
    }
}
