package org.academy.addon.common.mentalout;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.common.ability.AbilityDefenseEffects;

public final class MentaloutDefenseEffects {
    private MentaloutDefenseEffects() {
    }

    public static void setTrueResistance(LivingEntity subject, ResourceLocation source, double points, boolean enabled) {
        AbilityDefenseEffects.setTrueResistance(subject, source, points, enabled);
    }

    public static float damageCpCost(float finalDamage, float threshold, float maximumCost) {
        return Float.isFinite(finalDamage) && finalDamage > threshold
                ? Math.min(finalDamage, maximumCost) : 0.0f;
    }
}
