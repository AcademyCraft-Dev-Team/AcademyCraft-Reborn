package org.academy.internal.common.world.damagesource;

import org.academy.api.common.damage.DamageComposition;
import net.minecraft.advancements.triggers.CriteriaTriggers;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.internal.common.ability.aeromanip.AeromanipSuffocationRuntime;
import org.academy.internal.common.ability.aeromanip.skills.lv3.AtmosphereShield;
import org.academy.api.server.ability.EntityAbilityService;
import org.academy.api.server.ability.ServerAddonHooks;
import org.academy.internal.common.attribute.PlayerAttributeRuntime;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

public final class SkillDamageUtil {
    private static final Logger LOGGER = AcademyCraft.getLogger();
    private static final float EPSILON = 0.0001f;

    private SkillDamageUtil() {
    }

    public static boolean apply(ServerPlayer attacker, LivingEntity target, Skill skill,
                                ResourceKey<DamageType> type, float amount) {
        if (attacker == null || target == null || skill == null || type == null) return false;
        if (!(amount > 0.0f) || !Float.isFinite(amount) || !target.isAlive()) return false;
        if (target == attacker || DamageTypes.isImmunePlayer(target instanceof Player p ? p : null)) {
            return false;
        }
        if (FriendlyFireSetting.shouldPrevent(attacker, target)) return false;
        if (!(target.level() instanceof ServerLevel level)) return false;

        var baseSource = SkillDamageSource.of(attacker, skill, type);
        AeromanipSuffocationRuntime.applyActiveSkillBuildup(attacker, target, skill);
        var source = AeromanipSuffocationRuntime.transformSourceIfNeeded(attacker, target, baseSource);
        var scaledAmount = AeromanipSuffocationRuntime.scaleAeromanipDamage(attacker, target, skill, amount);
        if (DamageTypes.usesVerifiedTrueHealth(source)) {
            return applyVerifiedTrueHealth(target, source, scaledAmount);
        }
        if (DamageTypes.usesDirectActuallyHurt(source)) {
            return applyDirectDamage(level, attacker, target, skill, source, scaledAmount);
        }
        return org.academy.api.server.damage.HealthDamageObservations.dispatch(target, source, scaledAmount,
                () -> target.hurtServer(level, source, scaledAmount));
    }

    public static boolean apply(ServerPlayer attacker, LivingEntity target, Skill skill,
                                ResourceKey<DamageType> type, float amount, float maximumHealthPart) {
        if (attacker == null || target == null || skill == null || type == null) return false;
        if (!(target.level() instanceof ServerLevel level) || !target.isAlive()
                || target == attacker || FriendlyFireSetting.shouldPrevent(attacker, target)
                || DamageTypes.isImmunePlayer(target instanceof Player p ? p : null)
                || !(amount > 0.0f) || !Float.isFinite(amount)) return false;
        var baseSource = SkillDamageSource.of(attacker, skill, type);
        AeromanipSuffocationRuntime.applyActiveSkillBuildup(attacker, target, skill);
        var source = AeromanipSuffocationRuntime.transformSourceIfNeeded(attacker, target, baseSource);
        var scaledAmount = AeromanipSuffocationRuntime.scaleAeromanipDamage(
                attacker, target, skill, amount, maximumHealthPart);
        return DamageComposition.withMaximumHealthPart(
                target, source, maximumHealthPart,
                () -> DamageTypes.usesVerifiedTrueHealth(source)
                        ? applyVerifiedTrueHealth(target, source, scaledAmount)
                        : DamageTypes.usesDirectActuallyHurt(source)
                        ? applyDirectDamage(level, attacker, target, skill, source, scaledAmount)
                        : org.academy.api.server.damage.HealthDamageObservations.dispatch(target, source, scaledAmount,
                                () -> target.hurtServer(level, source, scaledAmount)));
    }

    public static boolean applyDirect(ServerLevel level, LivingEntity target,
                                      SkillDamageSource source, float amount) {
        return applyDirect(level, target, source, amount, true);
    }

    public static boolean applyDirect(ServerLevel level, LivingEntity target,
                                      DamageSource source, float amount) {
        if (source instanceof SkillDamageSource skillSource) {
            return applyDirect(level, target, skillSource, amount);
        }
        if (target == null || source == null || target.level() != level || !target.isAlive()
                || !(amount > 0.0f) || !Float.isFinite(amount)
                || source.getEntity() == target || source.getDirectEntity() == target) return false;
        var attacker = PvpSetting.resolveAttacker(source);
        if (FriendlyFireSetting.shouldPrevent(attacker, target)
                || DamageTypes.isImmunePlayer(target instanceof Player player ? player : null)) return false;
        if (DamageTypes.usesVerifiedTrueHealth(source)) return applyVerifiedTrueHealth(target, source, amount);
        return applyDirectDamage(level, attacker, target, null, source, amount);
    }

    private static boolean canApplyDirectDamage(ServerLevel level, LivingEntity target,
                                                DamageSource source, float amount) {

        return level != null && target != null && source != null && target.level() == level
                && amount > 0.0f && Float.isFinite(amount) && !target.isRemoved() && target.isAlive()
                && !target.dead
                && source.getEntity() != target && source.getDirectEntity() != target;
    }

    public static boolean applyDirectFromHurtServer(
            ServerLevel level,
            LivingEntity target,
            SkillDamageSource source,
            float amount
    ) {
        return applyDirect(level, target, source, amount, false);
    }

    private static boolean applyDirect(
            ServerLevel level,
            LivingEntity target,
            SkillDamageSource source,
            float amount,
            boolean notifyCustomHurt
    ) {
        if (!canApplyDirectDamage(level, target, source, amount)) return false;
        if (ServerAddonHooks.blocksFriendlySkillDamage(target, source)) return false;
        if (!(source.getEntity() instanceof LivingEntity actor)) return false;
        boolean verified = DamageTypes.usesVerifiedTrueHealth(source);
        if (!(actor instanceof ServerPlayer) && (!verified || actor != source.getDirectEntity()
                || !actor.isAlive() || !EntityAbilityService.mayEngage(actor, target))) {
            return false;
        }
        var attacker = PvpSetting.resolveAttacker(source);
        if (FriendlyFireSetting.shouldPrevent(attacker, target)) return false;
        if (DamageTypes.isImmunePlayer(target instanceof Player p ? p : null)) {
            return false;
        }
        AeromanipSuffocationRuntime.applyActiveSkillBuildup(attacker, target, source.getSkill());
        var effectiveSource = AeromanipSuffocationRuntime.transformSourceIfNeeded(attacker, target, source);
        var scaledAmount = AeromanipSuffocationRuntime.scaleAeromanipDamage(
                attacker, target, source.getSkill(), amount, DamageComposition.maximumHealthPart(target, source));
        if (DamageTypes.usesVerifiedTrueHealth(effectiveSource)) {
            var handler = new CTAEntityActuallyHurt(target);
            return notifyCustomHurt
                    ? handler.actuallyHurt(effectiveSource, scaledAmount, true)
                    : handler.actuallyHurtFromHurtServer(effectiveSource, scaledAmount, true);
        }
        return applyDirectDamage(level, attacker, target, source.getSkill(), effectiveSource, scaledAmount);
    }

    public static boolean applyVerifiedTrueHealth(
            LivingEntity target,
            DamageSource source,
            float amount
    ) {
        if (target == null || source == null
                || !(amount > 0.0f) || !Float.isFinite(amount)
                || !target.isAlive()) return false;
        if (!DamageTypes.usesVerifiedTrueHealth(source)) return false;
        if (!(target.level() instanceof ServerLevel)) return false;
        if (source.getEntity() == target || source.getDirectEntity() == target) return false;
        var attacker = PvpSetting.resolveAttacker(source);
        if (FriendlyFireSetting.shouldPrevent(attacker, target)) return false;
        if (DamageTypes.isImmunePlayer(target instanceof Player player ? player : null)) return false;
        return new CTAEntityActuallyHurt(target).actuallyHurt(source, amount, true);
    }

    private static boolean applyDirectDamage(ServerLevel level, @Nullable ServerPlayer attacker,
                                                   LivingEntity target, @Nullable Skill skill,
                                                   DamageSource source, float amount) {
        if (!canApplyDirectDamage(level, target, source, amount)) return false;
        if (AtmosphereShield.Server.negateDamage(target, source, amount)) return false;
        try (var ignored = org.academy.api.server.damage.HealthDamageObservations.begin(target, source, amount)) {
            return applyDirectWithFallback(level, attacker, target, skill, source, amount);
        }
    }

    private static boolean applyDirectWithFallback(ServerLevel level, @Nullable ServerPlayer attacker,
                                                   LivingEntity target, @Nullable Skill skill,
                                                   DamageSource source, float amount) {
        if (!canApplyDirectDamage(level, target, source, amount)) return false;
        var beforeHealth = target.getHealth();
        var beforeAbsorption = target.getAbsorptionAmount();
        var invoker = target;
        var containers = invoker.damageContainers;
        var container = new DamageContainer(source, amount);
        containers.push(container);

        try {
            invoker.actuallyHurt(level, source, amount);
        } catch (Throwable error) {
            LOGGER.warn(
                    "Direct actuallyHurt failed for {}; preserving any damage already committed",
                    target.getStringUUID(),
                    error
            );
            PlayerAttributeRuntime.clearDamageContext();
        } finally {
            if (!containers.isEmpty() && containers.peek() == container) containers.pop();
            else containers.remove(container);
        }

        var healthDamage = Math.max(0.0f, beforeHealth - target.getHealth());
        var absorptionDamage = Math.max(0.0f, beforeAbsorption - target.getAbsorptionAmount());
        var committed = healthDamage > EPSILON || absorptionDamage > EPSILON;

        if (!committed) return false;

        completeDirectDamage(
                level, target, source, amount, healthDamage + absorptionDamage,
                attacker, skill, target.isDeadOrDying(), true
        );
        DamageCompletionDeclaration.publish(
                target, source, container.getOriginalDamage(),
                healthDamage + absorptionDamage, healthDamage);
        return true;
    }

    public static void completeProjectedDamage(LivingEntity target, DamageSource source,
                                               float originalAmount, float inflictedAmount) {
        if (!(target.level() instanceof ServerLevel level)) return;
        target.getCombatTracker().recordDamage(source, inflictedAmount);
        var attacker = PvpSetting.resolveAttacker(source);
        var skill = source instanceof SkillDamageSource skillSource ? skillSource.getSkill() : null;
        boolean completedDeath = target.dead
                && org.academy.internal.server.entity.EntityDeathRuntime.isLethal(target);
        completeDirectDamage(level, target, source, originalAmount, inflictedAmount,
                attacker, skill, completedDeath, false);
        DamageCompletionDeclaration.publish(target, source, originalAmount, inflictedAmount);
    }

    public static void completeDamageFeedback(LivingEntity target, DamageSource source, boolean lethal) {
        if (!(target.level() instanceof ServerLevel level)
                || !org.academy.api.server.damage.HealthDamageObservations.claimDamageFeedback(target, source)) return;
        target.damageCooldownTime = 0;
        target.needsSync = true;
        if (!org.academy.api.server.ability.VectorGuardActions.suppressesHurtFeedback(target)) {
            target.hurtDuration = 10;
            target.hurtTime = target.hurtDuration;
            target.walkAnimation.setSpeed(1.5f);
            notifyCompletedDamage(target, () -> level.broadcastDamageEvent(target, source));
        }
        notifyCompletedDamage(target, () -> {
            var invoker = target;
            if (lethal) {
                var sound = invoker.getDeathSound();
                if (sound != null) target.playSound(sound, invoker.getSoundVolume(), target.getVoicePitch());
            } else {
                invoker.playHurtSound(source);
            }
            invoker.playSecondaryHurtSound(source);
        });
    }

    static void completeDirectDamage(
            ServerLevel level,
            LivingEntity target,
            DamageSource source,
            float originalAmount,
            float inflictedAmount,
            @Nullable ServerPlayer attacker,
            @Nullable Skill skill,
            boolean confirmedLethal,
            boolean checkDeathProtection
    ) {
        org.academy.api.server.damage.HealthDamageObservations.recordDamageLifecycle(target, source);
        var invoker = target;
        if (attacker != null) {
            target.setLastHurtByPlayer(attacker, 100);
            target.setLastHurtByMob(attacker);
        } else if (source.getEntity() instanceof LivingEntity livingAttacker) {
            target.setLastHurtByMob(livingAttacker);
        }
        invoker.lastHurt = originalAmount;
        invoker.lastDamageSource = source;
        invoker.lastDamageStamp = level.getGameTime();
        if (confirmedLethal) {
            var protectedFromDeath = checkDeathProtection && invoker.checkTotemDeathProtection(source);
            if (protectedFromDeath && !DamageTypes.usesVerifiedTrueHealth(source)) {
                confirmedLethal = false;
            } else {
                TrueDamageCompatibility.completeLethalDamage(level, target, source);
            }
        }
        completeDamageFeedback(target, source, confirmedLethal);

        notifyCompletedDamage(target, () -> {
            if (target instanceof ServerPlayer hurtPlayer) {
                CriteriaTriggers.ENTITY_HURT_PLAYER.trigger(
                        hurtPlayer, source, originalAmount, inflictedAmount, false);
            }
            if (attacker != null) {
                CriteriaTriggers.PLAYER_HURT_ENTITY.trigger(
                        attacker, target, source, originalAmount, inflictedAmount, false);
            }
        });

        notifyCompletedDamage(target, () -> {
            for (var effect : java.util.List.copyOf(target.getActiveEffects())) {
                notifyCompletedDamage(target, () -> effect.onMobHurt(level, target, source, inflictedAmount));
            }
        });

        var completion = new DamageContainer(source, originalAmount);
        completion.setNewDamage(inflictedAmount);
        completion.captureInflictedDamage();
        completion.setNewDamage(inflictedAmount);
        completion.setPostAttackInvulnerabilityTicks(0);
        completion.setShouldCauseSideEffects(false);
        if (!org.academy.api.server.damage.HealthDamageObservations.deferDamageCompletion(target, completion, true)) {
            notifyCompletedDamage(target, () -> target.onDamageTaken(completion));
        }
    }

    private static void notifyCompletedDamage(LivingEntity target, Runnable notification) {
        try {
            notification.run();
        } catch (Throwable error) {
            LOGGER.warn("Completed damage notification failed for {}", target.getUUID(), error);
        }
    }
}
