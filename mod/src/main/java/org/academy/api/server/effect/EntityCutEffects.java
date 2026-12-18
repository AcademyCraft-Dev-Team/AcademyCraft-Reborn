package org.academy.api.server.effect;

import net.minecraft.world.entity.LivingEntity;
import org.academy.api.common.effect.CutPlane;
import org.academy.internal.server.effect.EntityCutEffectRuntime;

import java.util.UUID;
import java.util.function.BooleanSupplier;

public final class EntityCutEffects {
    private EntityCutEffects() {
    }

    public static PreparedCut prepare(LivingEntity target, CutPlane plane) {
        return EntityCutEffectRuntime.prepare(target, plane);
    }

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

        boolean complete(boolean damageApplied);

        void cancel();

        @Override
        void close();
    }
}
