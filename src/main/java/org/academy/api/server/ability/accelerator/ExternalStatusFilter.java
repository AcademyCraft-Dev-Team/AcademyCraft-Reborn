package org.academy.api.server.ability.accelerator;

import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.LivingEntity;
import org.academy.internal.common.ability.accelerator.reflection.ExternalStatusFilters;

import java.util.List;
import java.util.Objects;

/**
 * Admission policy for custom entity statuses managed by another mod, such as a stored exposure.
 * Register descriptors during mod construction on both logical sides. The status owner keeps
 * its storage and calls {@link #blocks} before accumulation and before running symptoms.
 */
public final class ExternalStatusFilter {
    private ExternalStatusFilter() {
    }

    /**
     * Reuse a mob effect ID when the external status and that effect should share a rule.
     * In that case use the same category as the mob effect.
     */
    public record Status(Identifier id, MobEffectCategory category, String translationKey) {
        public Status {
            Objects.requireNonNull(id);
            Objects.requireNonNull(category);
            Objects.requireNonNull(translationKey);
        }
    }

    /** Registers a descriptor and returns the canonical descriptor for use at the call sites. */
    public static Status register(Status status) {
        return ExternalStatusFilters.register(status);
    }

    /** Returns a snapshot of the explicit descriptors, suitable for the effect picker. */
    public static List<Status> statuses() {
        return ExternalStatusFilters.statuses();
    }

    /**
     * Queries the target's policy on the owning server thread. A blocked status should skip new
     * harmful writes and side effects. Reads for saves, existing values, and treatment should
     * continue normally. Guarded targets use the caster's enabled filter. Unknown statuses and
     * client-side targets pass through.
     */
    public static boolean blocks(LivingEntity target, Status status) {
        return ExternalStatusFilters.blocks(target, status);
    }
}
