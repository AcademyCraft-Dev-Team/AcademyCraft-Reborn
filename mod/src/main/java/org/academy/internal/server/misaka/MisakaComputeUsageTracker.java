package org.academy.internal.server.misaka;

import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class MisakaComputeUsageTracker {
    private static final Map<UUID, Float> USAGE_MSK = new HashMap<>();
    private static final Map<UUID, Float> CHARGE_USAGE_MSK = new HashMap<>();
    private static final Map<UUID, Float> NETWORK_USAGE_MSK = new HashMap<>();

    private MisakaComputeUsageTracker() {
    }

    public static void addUsage(@Nullable UUID playerUuid, float msk) {
        if (playerUuid == null || !(msk > 0.0f) || !Float.isFinite(msk)) {
            return;
        }
        USAGE_MSK.merge(playerUuid, msk, Float::sum);
    }

    public static void addChargeUsage(@Nullable UUID playerUuid, float msk) {
        if (playerUuid == null || !Float.isFinite(msk) || msk == 0.0f) {
            return;
        }
        CHARGE_USAGE_MSK.merge(playerUuid, msk, Float::sum);
        float next = CHARGE_USAGE_MSK.getOrDefault(playerUuid, 0.0f);
        if (next <= 0.0f) {
            CHARGE_USAGE_MSK.remove(playerUuid);
        }
    }

    public static void setChargeUsage(@Nullable UUID playerUuid, float msk) {
        if (playerUuid == null) {
            return;
        }
        if (!Float.isFinite(msk) || msk <= 0.0f) {
            CHARGE_USAGE_MSK.remove(playerUuid);
        } else {
            CHARGE_USAGE_MSK.put(playerUuid, msk);
        }
    }

    public static void addNetworkUsage(@Nullable UUID networkId, float msk) {
        if (networkId == null || !(msk > 0.0f) || !Float.isFinite(msk)) {
            return;
        }
        NETWORK_USAGE_MSK.merge(networkId, msk, Float::sum);
    }

    public static float usedThisTick(@Nullable UUID playerUuid) {
        if (playerUuid == null) {
            return 0.0f;
        }
        return USAGE_MSK.getOrDefault(playerUuid, 0.0f);
    }

    public static float chargeUsed(@Nullable UUID playerUuid) {
        if (playerUuid == null) {
            return 0.0f;
        }
        return CHARGE_USAGE_MSK.getOrDefault(playerUuid, 0.0f);
    }

    public static float networkUsed(@Nullable UUID networkId) {
        if (networkId == null) {
            return 0.0f;
        }
        return NETWORK_USAGE_MSK.getOrDefault(networkId, 0.0f);
    }

    public static float peekBudget(UUID playerUuid) {
        return usedThisTick(playerUuid);
    }

    public static Map<UUID, Float> snapshot() {
        return Map.copyOf(USAGE_MSK);
    }

    public static Map<UUID, Float> chargeSnapshot() {
        return Map.copyOf(CHARGE_USAGE_MSK);
    }

    public static Map<UUID, Float> networkSnapshot() {
        return Map.copyOf(NETWORK_USAGE_MSK);
    }

    public static void clear() {
        USAGE_MSK.clear();
        CHARGE_USAGE_MSK.clear();
        NETWORK_USAGE_MSK.clear();
    }

    public static void clearPlayer(@Nullable UUID playerUuid) {
        if (playerUuid != null) {
            USAGE_MSK.remove(playerUuid);
            CHARGE_USAGE_MSK.remove(playerUuid);
        }
    }
}
