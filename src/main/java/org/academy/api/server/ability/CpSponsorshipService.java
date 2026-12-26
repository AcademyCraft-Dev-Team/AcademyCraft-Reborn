package org.academy.api.server.ability;

import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.UUID;

/**
 * Allows an active coordinator (e.g. Mentalout Coordinated Empowerment) to pay CP shortfalls
 * when the coordinated player lacks sufficient CP to execute a skill.
 */
public final class CpSponsorshipService {
    public interface Sponsor {
        boolean payShortfall(UUID targetPlayerId, float shortfall);
    }

    private static final ThreadLocal<Boolean> IN_SPONSORSHIP = ThreadLocal.withInitial(() -> false);
    private static volatile @Nullable Sponsor sponsor;

    private CpSponsorshipService() {
    }

    public static void install(Sponsor implementation) {
        sponsor = Objects.requireNonNull(implementation);
    }

    public static boolean tryPayShortfall(UUID targetPlayerId, float shortfall) {
        var current = sponsor;
        if (current == null || targetPlayerId == null || !Float.isFinite(shortfall) || shortfall <= 0.0f) {
            return false;
        }
        if (Boolean.TRUE.equals(IN_SPONSORSHIP.get())) return false;
        IN_SPONSORSHIP.set(true);
        try {
            return current.payShortfall(targetPlayerId, shortfall);
        } finally {
            IN_SPONSORSHIP.set(false);
        }
    }
}
