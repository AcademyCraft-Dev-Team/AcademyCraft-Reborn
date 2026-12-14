package org.academy.api.server.ability.accelerator;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.ability.AbilityActorContext;
import org.academy.api.server.ability.AbilityExecutionHandle;
import org.academy.internal.server.time.VectorTimeRuntime;

import java.util.List;

/**
 * Server-thread temporal effects for authorized skills, programs and entity casters.
 * Callers own unlock checks, costs and cooldowns. Tick once at the end of each physical
 * server tick, including while the caster is frozen. Stop on cancellation or loss of authority.
 * A rejected start throws IllegalArgumentException or IllegalStateException.
 */
public final class VectorTimeEffects {
    private VectorTimeEffects() {}

    /** Check rate admission and current control availability without reserving a lease. */
    public static boolean canApplyLocalRate(AbilityActorContext actor, Entity target, double scale, int ticks) {
        return VectorTimeRuntime.canApplyLocalRate(actor, target, scale, ticks);
    }

    /** Hold an owned projectile (0), slow an enemy (0.5), or accelerate self or an owned projectile (1.5). */
    public static AbilityExecutionHandle applyLocalRate(AbilityActorContext actor, Entity target, double scale, int ticks) {
        return VectorTimeRuntime.rate(actor, target, scale, ticks);
    }

    /** Check the fixed center and duration without establishing a field or claiming its occupants. */
    public static boolean canStasis(AbilityActorContext actor, Vec3 center, int ticks) {
        return VectorTimeRuntime.canStasis(actor, center, ticks);
    }

    /** Fixed five-block sphere. New entrants share its original expiry. */
    public static AbilityExecutionHandle stasis(AbilityActorContext actor, Vec3 center, int ticks) {
        return VectorTimeRuntime.stasis(actor, center, ticks);
    }

    /**
     * Checks the actual control lease, not just whether the target is inside a sphere.
     *
     * @param handle execution returned by {@link #stasis}
     * @param target entity being observed on the server thread
     * @return whether this specific execution currently holds the target in stasis
     */
    public static boolean ownsStasis(AbilityExecutionHandle handle, Entity target) {
        return VectorTimeRuntime.ownsStasis(handle, target);
    }

    /** Reserves the dimension's motion timeline. Redirect is restricted to hostile non-player targets. */
    public static Recording recordMotion(AbilityActorContext actor, LivingEntity target, boolean redirect) {
        return VectorTimeRuntime.record(actor, target, redirect);
    }

    public interface Recording extends AbilityExecutionHandle {
        /** Consume the recording once. Relative yaw follows Minecraft (positive 90 turns +X toward +Z). */
        boolean rewind(double yawDegrees);

        /** Immutable projected positions in chronological order, clipped at the first obstruction. */
        List<Vec3> preview(double yawDegrees);
    }
}
