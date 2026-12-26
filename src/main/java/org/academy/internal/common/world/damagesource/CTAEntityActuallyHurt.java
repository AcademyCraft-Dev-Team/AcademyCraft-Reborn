package org.academy.internal.common.world.damagesource;

import org.academy.internal.common.ability.mentalout.skills.lv4.PainSuppression;

import org.academy.api.common.damage.DamageComposition;
import org.academy.api.server.damage.HealthDamageObservations;
import org.academy.api.server.entity.VitalSuppressionService;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.gameevent.GameEvent;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.internal.common.ability.accelerator.skills.lv2.KineticEnergyApplied;
import org.academy.internal.common.ability.aeromanip.skills.lv3.AtmosphereShield;
import org.academy.internal.common.ability.level0.skills.OutputControl;
import org.academy.internal.common.attribute.PlayerAttributeRuntime;
import org.academy.internal.common.entitycontrol.EntityControlApi;
import org.academy.internal.common.ability.program.ProgramDamage;
import org.academy.internal.common.entitycontrol.TrueHealthOffsetRuntime;
import org.academy.internal.common.world.entity.misaka.protection.MisakaVitalState;
import org.jspecify.annotations.Nullable;

/**
 * Applies an exact subtraction to the resolved combat-health pool after normal damage hooks run.
 */
public final class CTAEntityActuallyHurt {
    private static final float EPSILON = 0.05f;
    private final LivingEntity entity;

    public CTAEntityActuallyHurt(LivingEntity entity) {
        this.entity = entity;
    }

    public static float readTrueHealth(LivingEntity entity) {
        return TrueHealthOffsetRuntime.effectiveHealth(entity);
    }

    public static void writeTrueHealth(LivingEntity entity, float value) {
        PlayerAttributeRuntime.runWithoutResistance(() -> EntityControlApi.forceSetTrueHealth(entity, value));
    }

    public static void simulateMarkedDeath(LivingEntity entity, ServerPlayer killer, DamageSource source) {
        if (entity == null || killer == null || source == null) return;
        var health = Math.max(1.0f, readTrueHealth(entity));
        new CTAEntityActuallyHurt(entity).actuallyHurt(source, health + 1.0f, true);
    }

    private static @Nullable ServerPlayer resolveOwnerPlayer(DamageSource source) {
        return PvpSetting.resolveAttacker(source);
    }

    public boolean actuallyHurt(DamageSource source, float amount, boolean special) {
        return actuallyHurt(source, amount, special, true);
    }

    boolean actuallyHurtFromHurtServer(DamageSource source, float amount, boolean special) {
        return actuallyHurt(source, amount, special, false);
    }

    private boolean actuallyHurt(
            DamageSource source,
            float amount,
            boolean special,
            boolean notifyCustomHurt
    ) {
        if (entity == null || source == null || !(entity.level() instanceof ServerLevel level)) return false;
        if (!Float.isFinite(amount) || amount <= 0.0f || entity.isDeadOrDying()) return false;
        if (entity instanceof Player player && DamageTypes.isImmunePlayer(player)) return false;
        if (shouldPreventFriendlyFire(source)) return false;

        var abyssMode = ProgramDamage.activeMode(source);
        if (abyssMode != null) {
            float amplified = OutputControl.adjustDamage(source, amount);
            amplified = KineticEnergyApplied.Events.augmentActorTrueDamage(entity, source, amplified);
            if (!(amplified > 0.0f) || !Float.isFinite(amplified)) return false;
            if (notifyCustomHurt) {
                TrueDamageCompatibility.notifyCustomHurt(entity, level, source, amplified);
            }
            if (notifyCustomHurt && org.academy.internal.common.ability.accelerator.reflection.ActorVectorReflection.active(entity)) {
                amplified = org.academy.internal.common.ability.accelerator.reflection.ActorVectorReflection.intercept(entity, source, amplified);
            }
            if (notifyCustomHurt && entity instanceof net.minecraft.server.level.ServerPlayer player
                    && org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection.Server
                    .usesFullInstanceProtection(player)) {
                org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection.Server
                        .hurtServer(player, level, source, amplified);
            }
            if (!(amplified > 0.0f) || !Float.isFinite(amplified)) return false;
            float before = readTrueHealth(entity);
            if (before == Float.POSITIVE_INFINITY) before = entity.getMaxHealth();
            if (!Float.isFinite(before) || before <= 0.0f) return false;
            return ProgramDamage.applyAbyssAfterAmplification(entity, source, amplified, before, abyssMode);
        }
        var reducedAmount = PlayerAttributeRuntime.reduceDamage(entity, amount, 0.08);
        var adjustedAmount = OutputControl.adjustDamage(source, reducedAmount);
        if (adjustedAmount != reducedAmount) {
            var percentage = Math.min(amount,
                    DamageComposition.maximumHealthPart(entity, source));
            adjustedAmount = reducedAmount + (adjustedAmount - reducedAmount) * (1.0f - percentage / amount);
        }
        adjustedAmount = CategoryDamageRuntime.outgoingDamage(source, adjustedAmount);
        adjustedAmount = org.academy.api.server.ability.SkillTuning.scaleSkillDamage(
                source, adjustedAmount, DamageComposition.maximumHealthPart(entity, source));
        if (!(adjustedAmount > 0.0f) || !Float.isFinite(adjustedAmount)) return false;
        adjustedAmount = KineticEnergyApplied.Events.augmentActorTrueDamage(entity, source, adjustedAmount);
        if ((source.is(DamageTypes.CTA) || source.is(DamageTypes.VEC))
                && source.getEntity() instanceof ServerPlayer attackerPlayer
                && org.academy.api.server.ability.CoordinatedEmpowermentQuery.isCoordinated(attackerPlayer)) {
            adjustedAmount *= 1.3f;
        }
        if (AtmosphereShield.Server.negateDamage(entity, source, adjustedAmount)) return false;
        if (notifyCustomHurt) {
            TrueDamageCompatibility.notifyCustomHurt(entity, level, source, adjustedAmount);
        }
        try (var ignored = org.academy.api.server.damage.HealthDamageObservations.begin(entity, source, adjustedAmount)) {
            if (notifyCustomHurt && org.academy.internal.common.ability.accelerator.reflection.ActorVectorReflection.active(entity)) {
                adjustedAmount = org.academy.internal.common.ability.accelerator.reflection.ActorVectorReflection.intercept(entity, source, adjustedAmount);
            }
            if (notifyCustomHurt && entity instanceof net.minecraft.server.level.ServerPlayer player
                    && org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection.Server
                    .usesFullInstanceProtection(player)) {
                org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection.Server
                        .hurtServer(player, level, source, adjustedAmount);
            }
            adjustedAmount = org.academy.api.server.damage.HealthDamageObservations
                    .admittedDamage(entity, source, adjustedAmount);
            if (!(adjustedAmount > 0)) return false;
            float before = readTrueHealth(entity);
            org.academy.api.server.damage.HealthDamageObservations.freezeIntendedDamage(entity, source, adjustedAmount, true);
            var finalAmount = adjustedAmount;
            var applied = new boolean[1];
            OutputControl.runWithoutDamageScaling(
                    () -> PlayerAttributeRuntime.runWithoutResistance(
                            () -> applied[0] = apply(level, source, finalAmount)
                    )
            );
            // The outer receipt survives a target wrapper returning before the original apply body.
            float intendedHealth = org.academy.api.server.damage.HealthDamageObservations.commitIntendedDamage(entity, source);
            boolean settled = applied[0] || Float.isFinite(intendedHealth) && intendedHealth < before;
            if (settled && reducedAmount < amount) PainSuppression.Server.onResistanceApplied(entity);
            return settled;
        }
    }

    private boolean apply(ServerLevel level, DamageSource source, float amount) {
        try (var ignored = org.academy.api.server.damage.HealthDamageObservations.begin(entity, source, amount)) {
            var before = readTrueHealth(entity);
            if (!Float.isFinite(before) || before <= 0.0f) return false;
            org.academy.api.server.damage.HealthDamageObservations.resolveIntendedDamage(entity, source, amount, true);
            var expected = Math.max(0.0f, before - amount);
            var settledHealth = new float[]{expected};
            boolean accepted;
            if (!TrueHealthOffsetRuntime.permits(entity, expected)) {
                accepted = false;
            } else if (MisakaVitalState.protects(entity)) {
                accepted = MisakaVitalState.trueDamage(entity, source, expected);
                settledHealth[0] = readTrueHealth(entity);
            } else {
                accepted = org.academy.api.server.damage.HealthLossGuards.commit(entity, before, expected, protectedHealth -> {
                    var resolved = (float) protectedHealth;
                    settledHealth[0] = resolved;
                    var wrote = EntityControlApi.forceSetTrueHealth(entity, resolved);
                    if (resolved < before && TrueHealthOffsetRuntime.overridesHealth(entity)) {
                        // A stronger intent provider may settle even a refused write. Only charge
                        // this guard for a verified physical write or our own timed projection.
                        var physical = wrote && Math.abs(readTrueHealth(entity) - resolved) <= EPSILON;
                        return HealthDamageObservations.projectTrueHealthIntent(entity, source, resolved) || physical;
                    }
                    var projected = resolved < before && TrueHealthOffsetRuntime.install(entity, resolved);
                    var observedHealth = readTrueHealth(entity);
                    return (wrote || projected) && Float.isFinite(observedHealth)
                            && Math.abs(observedHealth - resolved) <= EPSILON;
                });
            }
            float intendedHealth = org.academy.api.server.damage.HealthDamageObservations.commitIntendedDamage(entity, source);
            if (Float.isFinite(intendedHealth) && intendedHealth < before) {
                accepted = true;
                settledHealth[0] = intendedHealth;
            }
            if (!accepted) return false;
            VitalSuppressionService.recordCommittedHealth(entity, settledHealth[0]);
            expected = settledHealth[0];
            if (expected >= before) return false;
            var observed = readTrueHealth(entity);

            // Unsupported custom pools retain their legacy best-effort cap; never stack it with projection.
            if (!MisakaVitalState.protects(entity)
                    && !TrueHealthOffsetRuntime.overridesHealth(entity)
                    && !TrueHealthOffsetRuntime.supports(entity) && expected > 0) {
                EntityControlApi.capTrueHealthTemporarily(entity, expected, 2L);
            }
            var inflicted = Math.max(0.0f, before - observed);
            var declarationDamage = DamageCompletionDeclaration.resolveHealthDamageForDeclaration(
                    before, expected, observed, amount
            );
            if (!(inflicted > 0.0f)) {
                DamageCompletionDeclaration.publish(entity, source, amount, declarationDamage);
                return false;
            }

            entity.getCombatTracker().recordDamage(source, inflicted);
            var attacker = resolveOwnerPlayer(source);
            var skill = source instanceof SkillDamageSource skillSource ? skillSource.getSkill() : null;
            SkillDamageUtil.completeDirectDamage(
                    level, entity, source, amount, inflicted, attacker, skill,
                    expected == 0.0f, true
            );
            try {
                entity.gameEvent(GameEvent.ENTITY_DAMAGE);
                if (entity instanceof Player player) player.getFoodData().addExhaustion(source.getFoodExhaustion());
            } catch (RuntimeException error) {
                org.academy.AcademyCraft.LOGGER.warn("Completed true-health feedback failed for {}", entity.getUUID(), error);
            }
            DamageCompletionDeclaration.publish(entity, source, amount, declarationDamage);
            return true;
        }
    }

    private boolean shouldPreventFriendlyFire(DamageSource source) {
        var owner = resolveOwnerPlayer(source);
        return owner != null && CtaFriendlyFireWhitelist.shouldProtect(owner, entity);
    }
}
