package org.academy.addon.common.mentalout.control;

import net.minecraft.world.entity.LivingEntity;
import org.academy.api.common.entitycontrol.MobGoalAccess;
import org.jspecify.annotations.Nullable;

public interface MentalControlMobAccess extends MobGoalAccess {
    @Nullable LivingEntity academy$getRawMentalControlTarget();
}
