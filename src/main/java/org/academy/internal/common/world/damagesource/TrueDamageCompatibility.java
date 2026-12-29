package org.academy.internal.common.world.damagesource;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.academy.AcademyCraft;
import org.academy.api.server.damage.HealthLossGuards;
import org.academy.api.server.entity.EntityDeathService;
import org.academy.internal.common.entitycontrol.EntityControlApi;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/** Compatibility bridge for verified true-damage notification and lethal settlement. */
public final class TrueDamageCompatibility {
    private static final Logger LOGGER = AcademyCraft.getLogger();
    private static final ThreadLocal<@Nullable HurtProbe> HURT_PROBE = new ThreadLocal<>();
    private static final ClassValue<Boolean> CUSTOM_HURT_SERVER = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            try {
                return type.getMethod(
                        "hurtServer",
                        ServerLevel.class,
                        DamageSource.class,
                        float.class
                ).getDeclaringClass() != LivingEntity.class;
            } catch (Throwable ignored) {
                return false;
            }
        }
    };

    private TrueDamageCompatibility() {
    }

    /**
     * Runs a custom hurt override without allowing its ordinary health path to replace or cap the
     * authoritative CTA/VEC subtraction that follows.
     */
    public static void notifyCustomHurt(
            @Nullable LivingEntity target,
            @Nullable ServerLevel level,
            @Nullable DamageSource source,
            float amount
    ) {
        if (target == null || level == null || source == null
                || !(amount > 0.0f) || !Float.isFinite(amount)
                || HURT_PROBE.get() != null
                || !CUSTOM_HURT_SERVER.get(target.getClass())) {
            return;
        }

        var healthBefore = EntityControlApi.getAuthoritativeHealth(target);
        var absorptionBefore = target.getAbsorptionAmount();
        var probe = new HurtProbe(target, source);
        HURT_PROBE.set(probe);
        try {
            HealthLossGuards.maintenance(target, () -> target.hurtServer(level, source, amount));
        } catch (Throwable error) {
            LOGGER.warn(
                    "Custom true-damage hurt notification failed for {}",
                    target.getStringUUID(),
                    error
            );
        } finally {
            HURT_PROBE.remove();
            if (Float.isFinite(healthBefore)
                    && Math.abs(EntityControlApi.getAuthoritativeHealth(target) - healthBefore) > 0.0001f) {
                HealthLossGuards.maintenance(target, () -> EntityControlApi.forceSetTrueHealth(target, healthBefore));
            }
            if (Float.isFinite(absorptionBefore)
                    && Math.abs(target.getAbsorptionAmount() - absorptionBefore) > 0.0001f) {
                target.setAbsorptionAmount(absorptionBefore);
            }
        }
    }

    /**
     * Called at the head of LivingEntity.hurtServer. Returning true suppresses only the base
     * health mutation reached from a custom notification pass; the custom override itself has
     * already run.
     */
    public static boolean isHurtNotification(LivingEntity target) {
        var probe = HURT_PROBE.get();
        return probe != null && probe.target == target;
    }

    public static boolean isHurtProbe(LivingEntity target, DamageSource source) {
        var probe = HURT_PROBE.get();
        return probe != null && probe.target == target && probe.source == source;
    }

    /** Completes the full death lifecycle for a health submission already committed as lethal. */
    public static boolean completeLethalDamage(ServerLevel level, LivingEntity target, DamageSource source) {
        return EntityDeathService.completeLethalDamage(level, target, source);
    }

    private record HurtProbe(LivingEntity target, DamageSource source) {}
}
