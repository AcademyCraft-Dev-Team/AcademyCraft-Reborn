package org.academy.internal.common.world.entity.misaka.protection;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;

public final class MisakaProtectionRuntime {
    private MisakaProtectionRuntime() {
    }

    public static boolean fallback() {
        return true;
    }

    public static boolean blocksDeath(Entity entity) {
        return entity instanceof MisakaSisterEntity;
    }

    public static float health(LivingEntity subject) {
        return floor(MisakaVitalState.health(subject, 1), 1);
    }

    public static float maximum(LivingEntity subject) {
        return floor(MisakaVitalState.maximum(subject, 20), 20);
    }

    static float floor(float value, float minimum) {
        return Float.isFinite(value) ? Math.max(value, minimum) : minimum;
    }
}
