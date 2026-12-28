package org.academy.internal.server.entity;

import net.minecraft.resources.Identifier;
import org.academy.api.server.entity.VitalSuppressionService;

import java.util.HashMap;
import java.util.Map;

/** Pure-clock model. Only accepted write receipts lower a contribution's ceiling. */
final class VitalSuppressionState {
    private final Map<Identifier, Contribution> sources = new HashMap<>();
    private long generation;

    synchronized void rebaseClock(long delta) {
        for (var contribution : sources.values()) {
            if (contribution.expires != Long.MAX_VALUE) contribution.expires = Math.addExact(contribution.expires, delta);
        }
    }

    synchronized long acquire(Identifier source, float health, long now, int durationTicks) {
        float bounded = Math.min(health, ceiling(now));
        var existing = sources.get(source);
        if (existing != null && existing.expires > now) bounded = Math.min(bounded, existing.ceiling);
        long token = ++generation;
        sources.put(source, new Contribution(token, bounded, deadline(now, durationTicks)));
        return token;
    }

    synchronized boolean active(Identifier source, long token, long now) {
        var contribution = sources.get(source);
        return contribution != null && contribution.token == token && contribution.expires > now;
    }

    synchronized boolean refresh(Identifier source, long token, long now, int durationTicks) {
        if (!active(source, token, now)) return false;
        var contribution = sources.get(source);
        contribution.expires = Math.max(contribution.expires, deadline(now, durationTicks));
        return true;
    }

    synchronized void release(Identifier source, long token) {
        var contribution = sources.get(source);
        if (contribution != null && contribution.token == token) sources.remove(source);
    }

    private static long deadline(long now, int durationTicks) {
        return durationTicks == VitalSuppressionService.UNTIL_RELEASED
                ? Long.MAX_VALUE : now + durationTicks;
    }

    synchronized float ceiling(long now) {
        float ceiling = Float.POSITIVE_INFINITY;
        for (var contribution : sources.values()) {
            if (contribution.expires > now) ceiling = Math.min(ceiling, contribution.ceiling);
        }
        return ceiling;
    }

    synchronized void committed(float health, long now) {
        if (!Float.isFinite(health) || health < 0) return;
        for (var contribution : sources.values()) {
            if (contribution.expires > now) contribution.ceiling = Math.min(contribution.ceiling, health);
        }
    }

    synchronized boolean prune(long now) {
        sources.values().removeIf(contribution -> contribution.expires <= now);
        return sources.isEmpty();
    }

    private static final class Contribution {
        final long token;
        float ceiling;
        long expires;

        Contribution(long token, float ceiling, long expires) {
            this.token = token;
            this.ceiling = ceiling;
            this.expires = expires;
        }
    }
}
