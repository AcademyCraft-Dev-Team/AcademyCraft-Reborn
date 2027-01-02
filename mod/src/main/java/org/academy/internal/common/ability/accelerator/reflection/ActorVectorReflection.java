package org.academy.internal.common.ability.accelerator.reflection;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import org.academy.api.common.ability.SkillProficiencyProfile;
import org.academy.api.common.entitycontrol.MentalImmunity;
import org.academy.api.server.ability.AbilityActorContext;
import org.academy.api.server.ability.AbilityExecutionHandle;
import org.academy.api.server.ability.EntityAbilityService;
import org.academy.api.server.ability.SkillTuning;
import org.academy.api.server.entity.SurvivalDefenseLease;
import org.academy.api.server.entity.SurvivalDefenseProfile;
import org.academy.api.server.time.TemporalApi;
import org.academy.api.server.time.TemporalImmunityLease;
import org.academy.internal.common.ability.accelerator.reflection.compat.*;
import org.academy.internal.common.ability.accelerator.skills.lv4.ReflectionFilter;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.entitycontrol.EntityControlApi;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.server.ability.HostileTargetRuntime;
import org.academy.internal.server.ability.HostileTargets;
import org.academy.internal.server.ability.SkillVfxService;
import org.academy.internal.server.entity.SurvivalDefense;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

public final class ActorVectorReflection implements AbilityExecutionHandle {
    private static final float INTENSITY = 1.0f;
    private static final Map<LivingEntity, ActorVectorReflection> ACTIVE = new IdentityHashMap<>();
    private final AbilityActorContext actor;
    private final SurvivalDefenseLease survival;
    private final TemporalImmunityLease temporal;
    private final ReflectionFilter.Data filter = new ReflectionFilter.Data();

    public ActorVectorReflection(AbilityActorContext actor) {
        this.actor = actor;
        var entity = actor.subject();
        VectorHealthLedger.arm(entity);
        survival = SurvivalDefense.acquire(entity, SurvivalDefenseProfile.absolute(1f));
        temporal = TemporalApi.get(entity).acquireTimeControlImmunity(entity);
        EntityControlApi.protectFromExternalRemoval(entity);
        MentalImmunity.set(entity, actor.skill().getKey(),
                Component.translatable("message.academy.misaka.protected.vector_filter"), true);
        ACTIVE.put(entity, this);
    }

    public static boolean active(LivingEntity entity) {
        return entity.level() instanceof ServerLevel level && level.getServer().isSameThread() && ACTIVE.containsKey(entity);
    }

    public static boolean protectedInstance(LivingEntity entity) {
        return entity instanceof ServerPlayer player ? VectorReflection.Server.usesFullInstanceProtection(player) : active(entity);
    }

    public static boolean blocksEffect(LivingEntity entity, MobEffectInstance effect) {
        return active(entity) && EntityMotionGuard.currentMotionSourceEntity() != entity
                && !ReflectionFilter.shouldAcceptEffect(ACTIVE.get(entity).filter, effect);
    }

    public static boolean blocksFilter(LivingEntity entity, Predicate<ReflectionFilter.Data> filter) {
        return active(entity) && filter.test(ACTIVE.get(entity).filter);
    }

    public static void settleMovement(LivingEntity entity) {
        var session = ACTIVE.get(entity);
        if (session == null) return;
        if (!session.pay(VectorDefenseCpBudget.Channel.PROJECTILE, VectorReflection.Server.projectileReflectionCost(0))) {
            EntityAbilityService.stop(entity, session.actor.skill().getKey());
        } else session.releaseIfDepleted();
    }

    public static float intercept(LivingEntity defender, DamageSource source, float damage) {
        if (!active(defender)) return damage;
        var session = ACTIVE.get(defender);
        if (!VectorReflection.Server.canReflectSource(defender, source)) return 0;
        if (damage > 0 && source.getEntity() instanceof ServerPlayer attacker)
            HostileTargetRuntime.mark(attacker, defender);
        if (VectorIncomingDamageCoordinator.isAnomalousDamage(damage)) {
            VectorReflection.Server.applyReflection(defender, session.actor.level(), source, damage);
            return 0;
        }
        var quote = session.quote(damage);
        if (quote.processedDamage() > 0 && session.pay(VectorDefenseCpBudget.Channel.DAMAGE, quote.baseCpCost())) {
            VectorReflection.Server.applyReflection(defender, session.actor.level(), source, quote.processedDamage());
            defender.damageCooldownTime = 0;
            session.releaseIfDepleted();
            return active(defender) ? 0 : quote.remainingDamage();
        }
        session.releaseIfDepleted();
        return active(defender) ? 0 : damage;
    }

    public static boolean linear(LivingEntity defender, float amount) {
        if (!active(defender)) return false;
        var session = ACTIVE.get(defender);
        var quote = session.quote(amount);
        if (!quote.isFull() || !session.pay(VectorDefenseCpBudget.Channel.DAMAGE, quote.baseCpCost())) return false;
        session.releaseIfDepleted();
        return true;
    }

    public static boolean projectile(LivingEntity defender, Projectile projectile, boolean apply) {
        if (!active(defender) || !VectorReflection.Server.canRedirectProjectileGeometry(defender, projectile))
            return false;
        var delta = defender.getBoundingBox().getCenter().subtract(projectile.position());
        var velocity = projectile.getDeltaMovement();
        if (delta.lengthSqr() > 1e-8 && velocity.dot(delta) <= 0) return false;
        if (!apply) return true;
        var session = ACTIVE.get(defender);
        if (!session.pay(VectorDefenseCpBudget.Channel.PROJECTILE, VectorReflection.Server.projectileReflectionCost(velocity.length())))
            return false;
        if (projectile.getOwner() instanceof ServerPlayer player && !VectorProjectileRedirects.isRedirected(projectile)) {
            HostileTargets.mark(player, defender);
        }
        VectorReflection.Server.turnProjectile(defender, projectile);
        SkillVfxService.distortionRing(session.actor.level(), projectile.position(), velocity.scale(-1), defender.getId());
        VectorReflection.Server.tryPlayReflectionSound(defender);
        session.releaseIfDepleted();
        return true;
    }

    @Override
    public boolean tick() {
        var entity = actor.subject();
        if (actor.resource().current() <= 1e-5 || entity.isRemoved() || entity.level() != actor.level()) return false;
        SurvivalDefense.repairNow(entity);
        VectorHealthLedger.repair(entity);
        entity.damageCooldownTime = 0;
        entity.hurtTime = entity.hurtDuration = entity.deathTime = 0;
        entity.syncVelocity = false;
        entity.clearFire();
        entity.setTicksFrozen(0);
        entity.setAirSupply(entity.getMaxAirSupply());
        if (entity.tickCount % 20 == 0 && actor.level().getEntity(entity.getUUID()) == entity
                && !actor.level().getChunkSource().hasEntityWithId(entity.getId()))
            actor.level().getChunkSource().addEntity(entity);
        for (var effect : List.copyOf(entity.getActiveEffects())) {
            if (blocksEffect(entity, effect)) entity.removeEffect(effect.getEffect());
        }
        return true;
    }

    @Override
    public void stop() {
        var entity = actor.subject();
        if (!ACTIVE.remove(entity, this)) return;
        survival.close();
        temporal.close();
        MentalImmunity.set(entity, actor.skill().getKey(), Component.empty(), false);
        EntityControlApi.allowExternalRemoval(entity);
        VectorHealthLedger.disarm(entity);
        VectorDefenseCpBudget.clear(entity);
        VectorAttackAttributionResolver.clear(entity);
        VectorReflectedDamageAccumulator.clear(entity);
    }

    private VectorDefenseProficiency.Result quote(float amount) {
        var capacity = (float) actor.resource().capacity();
        return VectorDefenseProficiency.calculate(amount, (float) actor.resource().current(), capacity,
                INTENSITY, actor.milestone(), capacity * .01f, false);
    }

    private boolean pay(VectorDefenseCpBudget.Channel channel, float raw) {
        var entity = actor.subject();
        float budget = VectorDefenseCpBudget.limitBaseCost(entity, channel, raw, INTENSITY, (float) actor.resource().capacity());
        float adjusted = actor.skill().getProficiencyProfile().adjustCost(SkillProficiencyProfile.CostKind.CONTINUOUS, actor.milestone(), budget);
        double cost = adjusted * SkillTuning.costMultiplier(entity.level().getServer(), actor.skill()) * INTENSITY;
        if (cost > 0) {
            int points = actor.skill().getProficiencyProfile().resolveIterationTicks(actor.milestone(), actor.skill().getIterationTicks(1));
            int duration = 20 * Math.max(1, SkillTuning.iterationTicks(entity.level().getServer(), actor.skill(), points));
            if (EntityAbilityService.inspect(entity).orElseThrow().cp().reserve(cost, duration) == null) return false;
            VectorDefenseCpBudget.record(entity, channel, (float) cost);
        }
        return true;
    }

    private void releaseIfDepleted() {
        if (actor.resource().current() <= 1e-5) EntityAbilityService.stop(actor.subject(), actor.skill().getKey());
    }
}
