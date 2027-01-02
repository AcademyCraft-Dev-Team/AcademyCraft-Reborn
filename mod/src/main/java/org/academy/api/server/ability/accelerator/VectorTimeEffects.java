package org.academy.api.server.ability.accelerator;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademySpatialServices;
import org.academy.api.server.ability.AbilityActorContext;
import org.academy.api.server.ability.AbilityExecutionHandle;

import java.util.List;

public final class VectorTimeEffects {
    private VectorTimeEffects() {
    }

    public static boolean canApplyLocalRate(AbilityActorContext actor, Entity target, double scale, int ticks) {
        return AcademySpatialServices.canApplyLocalRate(actor, target, scale, ticks);
    }

    public static AbilityExecutionHandle applyLocalRate(AbilityActorContext actor, Entity target, double scale, int ticks) {
        return AcademySpatialServices.applyLocalRate(actor, target, scale, ticks);
    }

    public static boolean canStasis(AbilityActorContext actor, Vec3 center, int ticks) {
        return AcademySpatialServices.canStasis(actor, center, ticks);
    }

    public static AbilityExecutionHandle stasis(AbilityActorContext actor, Vec3 center, int ticks) {
        return AcademySpatialServices.stasis(actor, center, ticks);
    }

    public static boolean ownsStasis(AbilityExecutionHandle handle, Entity target) {
        return AcademySpatialServices.ownsStasis(handle, target);
    }

    public static Recording recordMotion(AbilityActorContext actor, LivingEntity target, boolean redirect) {
        return AcademySpatialServices.recordMotion(actor, target, redirect);
    }

    public interface Recording extends AbilityExecutionHandle {

        boolean rewind(double yawDegrees);

        List<Vec3> preview(double yawDegrees);
    }
}
