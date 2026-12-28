package org.academy.internal.common.world.damagesource;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.gameevent.GameEvent;
import net.neoforged.neoforge.common.CommonHooks;
import org.academy.AcademyCraft;
import org.academy.api.server.entity.EntityDeathService;
import org.academy.internal.common.entitycontrol.EntityControlApi;
import org.academy.internal.common.entitycontrol.TrueHealthOffsetRuntime;
import org.academy.internal.server.damage.HealthLossGuards;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

public final class TrueDamageCompatibility {
    private static final Logger LOGGER = AcademyCraft.getLogger();
    private static final ThreadLocal<@Nullable HurtProbe> HURT_PROBE = new ThreadLocal<>();
    private static final ThreadLocal<@Nullable DeathAttempt> DEATH_ATTEMPT = new ThreadLocal<>();
    private static final @Nullable MethodHandle VANILLA_DIE = resolveVanillaDie();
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

    public static void notifyCustomHurt(
            @Nullable LivingEntity target,
            ServerLevel level,
            DamageSource source,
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

    public static boolean isHurtNotification(LivingEntity target) {
        var probe = HURT_PROBE.get();
        return probe != null && probe.target == target;
    }

    public static boolean isHurtProbe(LivingEntity target, DamageSource source) {
        var probe = HURT_PROBE.get();
        return probe != null && probe.target == target && probe.source == source;
    }

    public static void onVanillaDieEntered(LivingEntity target, DamageSource source) {
        var attempt = DEATH_ATTEMPT.get();
        if (attempt != null && attempt.target == target && attempt.source == source) {
            attempt.vanillaEntered = true;
        }
    }

    public static boolean completeLethalDamage(ServerLevel level, LivingEntity target, DamageSource source) {
        return EntityDeathService.completeLethalDamage(level, target, source);
    }

    static boolean needsVanillaDeathFallback(boolean deathCommitted, boolean vanillaEntered) {
        return !deathCommitted && !vanillaEntered;
    }

    private static boolean invokeVanillaDie(LivingEntity target, DamageSource source) {
        if (VANILLA_DIE == null) return false;
        try {
            VANILLA_DIE.invoke(target, source);
            return true;
        } catch (Throwable error) {
            LOGGER.warn(
                    "Direct LivingEntity death dispatch failed for {}",
                    target.getStringUUID(),
                    error
            );
            return false;
        }
    }

    private static boolean forceVanillaDeath(
            ServerLevel level,
            LivingEntity target,
            DamageSource source
    ) {
        if (CommonHooks.onLivingDeath(target, source)) return false;
        try {
            var credit = target.getKillCredit();
            if (credit != null) credit.awardKillScore(target, source);
            if (target.isSleeping()) target.stopSleeping();
            target.stopUsingItem();

            target.handleKillingBlow();
            target.getCombatTracker().recheckStatus();

            var killer = source.getEntity();
            if (killer == null || !killer.killedEntity(level, target, source)) {
                target.gameEvent(GameEvent.ENTITY_DIE);
                target.dropAllDeathLoot(level, source);
            }
            level.broadcastEntityEvent(target, (byte) 3);
            target.setPose(Pose.DYING);
            return isDeathCommitted(target);
        } catch (Throwable error) {
            LOGGER.warn(
                    "Fallback true-damage death completion failed for {}",
                    target.getStringUUID(),
                    error
            );
            return false;
        }
    }

    private static boolean isDeathCommitted(LivingEntity target) {
        return target.isRemoved() || target.dead;
    }

    private static void enforceDepletedHealth(LivingEntity target) {
        TrueHealthOffsetRuntime.commitDeath(target);
        HealthLossGuards.maintenance(target, () -> EntityControlApi.forceSetTrueHealth(target, 0.0f));
    }

    private static void restoreCanceledDeathHealth(LivingEntity target) {
        TrueHealthOffsetRuntime.clear(target);
        if (EntityControlApi.getAuthoritativeHealth(target) <= 0.0f) {
            EntityControlApi.forceSetTrueHealth(target, 1.0f);
        }
    }

    private static @Nullable MethodHandle resolveVanillaDie() {
        try {
            var lookup = MethodHandles.privateLookupIn(LivingEntity.class, MethodHandles.lookup());
            return lookup.findSpecial(
                    LivingEntity.class,
                    "die",
                    MethodType.methodType(void.class, DamageSource.class),
                    LivingEntity.class
            );
        } catch (Throwable error) {
            LOGGER.warn(
                    "Direct LivingEntity death dispatch is unavailable; using the accessor fallback",
                    error
            );
            return null;
        }
    }

    private record HurtProbe(LivingEntity target, DamageSource source) {
    }

    private static final class DeathAttempt {
        private final LivingEntity target;
        private final DamageSource source;
        private boolean vanillaEntered;

        private DeathAttempt(LivingEntity target, DamageSource source) {
            this.target = target;
            this.source = source;
        }
    }
}
