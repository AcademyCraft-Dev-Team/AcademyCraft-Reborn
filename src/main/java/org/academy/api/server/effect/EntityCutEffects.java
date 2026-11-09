package org.academy.api.server.effect;

import net.minecraft.world.entity.LivingEntity;
import org.academy.api.common.effect.CutPlane;
import org.academy.internal.server.effect.EntityCutEffectRuntime;

import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * Visual-only cutting effects shared by player skills, programs and non-player actors.
 * Call prepare before an authorized hit, then complete only after its entire damage call returns.
 * This API never damages, removes, hides or charges an entity and never changes drops.
 */
public final class EntityCutEffects {
    private EntityCutEffects() {
    }

    public static PreparedCut prepare(LivingEntity target, CutPlane plane) {
        return EntityCutEffectRuntime.prepare(target, plane);
    }

    /** Runs the caller's authorized damage operation and confirms the resulting death. */
    public static boolean apply(LivingEntity target, CutPlane plane, BooleanSupplier damage) {
        if (!target.isAlive() || target.isRemoved()) return false;
        try (var prepared = prepare(target, plane)) {
            boolean applied = damage.getAsBoolean();
            prepared.complete(applied);
            return applied;
        }
    }

    public interface PreparedCut extends AutoCloseable {
        UUID sessionId();

        /**
         * Returns true if an accepted death was queued for a final end-of-tick check.
         * False cancels the prepared visual. A lethal damage estimate is not damageApplied.
         * Duplicate completion is ignored. A totem or canceled death never commits the effect.
         */
        boolean complete(boolean damageApplied);

        void cancel();

        /** Abandons only a preparation that has not yet been completed. */
        @Override
        void close();
    }
}
