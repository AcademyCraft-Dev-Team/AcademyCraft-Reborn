package org.academy.internal.common.world.damagesource;

import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import org.academy.AcademyCraft;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.server.damage.HealthDamageObservations;
import org.academy.internal.common.ability.electromaster.skills.lv3.magneticweapon.MagneticWeaponAttackContext;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

public final class DamageCompletionDeclaration {
    private static final Logger LOGGER = AcademyCraft.getLogger();
    private DamageCompletionDeclaration() {
    }

    public static void publish(LivingEntity target, DamageSource source,
                               float originalAmount, float inflictedAmount) {
        publish(target, source, originalAmount, inflictedAmount, inflictedAmount);
    }

    public static void publish(@Nullable LivingEntity target, @Nullable DamageSource source,
                               float originalAmount, float inflictedAmount,
                               float healthDamage) {
        if (target == null || source == null
                || !isValid(originalAmount, inflictedAmount, healthDamage)) return;

        var snapshot = new DamageContainer(source, originalAmount);
        snapshot.setReduction(DamageContainer.Reduction.ABSORPTION, inflictedAmount - healthDamage);
        snapshot.setNewDamage(healthDamage);
        snapshot.setPostAttackInvulnerabilityTicks(0);
        if (HealthDamageObservations.deferDamageCompletion(target, snapshot, false)) return;
        complete(target, snapshot, false);
    }

    public static float inflicted(LivingDamageEvent.Post event) {
        return event.getNewDamage() + event.getReduction(DamageContainer.Reduction.ABSORPTION);
    }

    public static void complete(LivingEntity target, DamageContainer snapshot, boolean notifyTaken) {
        float inflictedDamage = snapshot.getNewDamage() + snapshot.getReduction(DamageContainer.Reduction.ABSORPTION);
        float healthDamage = snapshot.getNewDamage();
        if (notifyTaken) {
            try {
                target.onDamageTaken(snapshot);
            } catch (Throwable error) {
                LOGGER.warn("Completed damage callback failed for {}", target.getUUID(), error);
            }
        }
        snapshot.setNewDamage(healthDamage);
        try {
            CommonHooks.onLivingDamagePost(target, snapshot);
        } catch (Throwable error) {
            LOGGER.warn(
                    "A completed direct damage declaration failed for {}",
                    target.getStringUUID(),
                    error
            );
        }
        if (notifyTaken && inflictedDamage > 0) {
            try {
                var source = snapshot.getSource();
                if (MagneticWeaponAttackContext
                        .onHurt(source, target, inflictedDamage)) return;
                if (source instanceof SkillDamageSource skillSource
                        && source.getEntity() instanceof ServerPlayer attacker) {
                    if (!(source instanceof ReflectedSkillDamageSource reflected)
                            || reflected.shouldTriggerSkillCallbacks()) {
                        skillSource.getSkill().onHurt(attacker, target, inflictedDamage);
                    }
                }
            } catch (RuntimeException error) {
                LOGGER.warn("Completed skill damage callback failed for {}", target.getUUID(), error);
            }
        }
    }

    static boolean isValid(float originalAmount, float inflictedAmount) {
        return isValid(originalAmount, inflictedAmount, inflictedAmount);
    }

    static boolean isValid(float originalAmount, float inflictedAmount, float healthDamage) {
        return originalAmount > 0.0f && Float.isFinite(originalAmount)
                && inflictedAmount > 0.0f && Float.isFinite(inflictedAmount)
                && healthDamage >= 0.0f && Float.isFinite(healthDamage)
                && healthDamage <= inflictedAmount;
    }

    static float resolveHealthDamageForDeclaration(float before, float expected,
                                                   float observed, float acceptedAmount) {
        if (!(before > 0.0f) || !Float.isFinite(before)
                || expected < 0.0f || !Float.isFinite(expected)
                || observed < 0.0f || !Float.isFinite(observed)
                || !(acceptedAmount > 0.0f) || !Float.isFinite(acceptedAmount)) {
            return 0.0f;
        }

        var observedDamage = Math.max(0.0f, before - observed);
        if (observedDamage > 0.0f) return observedDamage;
        if (expected == before && observed == before) return Math.min(before, acceptedAmount);
        return 0.0f;
    }
}
