package org.academy.api.server.ability;

import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * Allows an active coordinator (e.g. Mentalout Coordinated Empowerment) to pay CP shortfalls
 * when the coordinated player lacks sufficient CP to execute a skill.
 */
public final class CpSponsorshipService {
    public interface Sponsor {
        AbilityResourceAccount.@Nullable Debit reserveShortfall(UUID targetPlayerId, float shortfall);
    }

    private static final ThreadLocal<Boolean> IN_SPONSORSHIP = ThreadLocal.withInitial(() -> false);
    private static volatile @Nullable Sponsor sponsor;

    private CpSponsorshipService() {
    }

    public static void install(Sponsor implementation) {
        sponsor = Objects.requireNonNull(implementation);
    }

    public static boolean tryPayShortfall(@Nullable UUID targetPlayerId, float shortfall) {
        return tryPayShortfallIf(targetPlayerId, shortfall, () -> true);
    }

    public static boolean tryPayShortfallIf(@Nullable UUID targetPlayerId, float shortfall, BooleanSupplier action) {
        var current = sponsor;
        if (current == null || targetPlayerId == null || !Float.isFinite(shortfall) || shortfall <= 0.0f) {
            return false;
        }
        if (IN_SPONSORSHIP.get()) return false;
        IN_SPONSORSHIP.set(true);
        try {
            var debit = current.reserveShortfall(targetPlayerId, shortfall);
            if (debit == null) return false;
            var success = false;
            try {
                if (!action.getAsBoolean()) return false;
                debit.commit();
                success = true;
                return true;
            } finally {
                if (!success) debit.rollback();
            }
        } finally {
            IN_SPONSORSHIP.set(false);
        }
    }
}
