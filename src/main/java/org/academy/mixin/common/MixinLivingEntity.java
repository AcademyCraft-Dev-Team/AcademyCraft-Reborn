package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.Holder;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import org.academy.api.client.util.QuantumUtil;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.common.entitycontrol.AttackDecision;
import org.academy.api.common.entitycontrol.MentalPerceptionApi;
import org.academy.api.server.ability.VectorDefenseProtection;
import org.academy.api.server.ability.teleport.SpatialInterference;
import org.academy.api.server.damage.DefenseFeedbackSuppression;
import org.academy.api.server.damage.HealthDamageObservations;
import org.academy.api.server.entity.SurvivalDefense;
import org.academy.api.server.entity.SurvivalDefenseAspect;
import org.academy.api.server.entity.EntityExecutionService;
import org.academy.api.server.entity.VitalSuppressionService;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.effect.TimedSkillEffectRuntime;
import org.academy.internal.common.ability.accelerator.skills.lv3.VectorDeviation;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.WingSurvivalRuntime;
import org.academy.internal.common.ability.accelerator.skills.lv5.*;
import org.academy.internal.common.ability.aeromanip.skills.lv3.AtmosphereShield;
import org.academy.internal.common.ability.level0.skills.OutputControl;
import org.academy.internal.common.ability.mentalout.control.MentalControlRuntime;
import org.academy.internal.common.ability.teleport.skills.lv3.FleshRipping;
import org.academy.internal.common.ability.teleport.skills.lv5.Flashing;
import org.academy.internal.common.attribute.PlayerAttributeRuntime;
import org.academy.internal.common.entitycontrol.EntityControlApi;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.common.world.damagesource.CategoryDamageRuntime;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.damagesource.SkillDamageUtil;
import org.academy.internal.common.world.damagesource.TrueDamageCompatibility;
import org.academy.internal.server.entity.EntityDeathRuntime;
import org.academy.internal.common.ability.accelerator.reflection.ActorVectorReflection;
import org.academy.internal.common.ability.accelerator.reflection.VectorHealthLedger;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
public abstract class MixinLivingEntity implements VectorHealthLedger.Access {
    @Unique private int academy$previousHurtTime;

    @Inject(method = "tick", at = @At("HEAD"))
    private void academy$sampleHurtTime(CallbackInfo ignoredCi) {
        if (LivingEntity.class.cast(this) instanceof Player player)
            academy$previousHurtTime = player.hurtTime;
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void academy$restoreHurtTime(CallbackInfo ignoredCi) {
        if (academy$previousHurtTime > 1 && LivingEntity.class.cast(this) instanceof Player player
                && player.hurtTime == 0 && EntityMotionGuard.protectReset(player))
            player.hurtTime = academy$previousHurtTime - 1;
    }
    @Inject(method = "stopUsingItem", at = @At("HEAD"), cancellable = true)
    private void academy$guardItemUse(CallbackInfo ci) {
        if (EntityMotionGuard.externalReset(LivingEntity.class.cast(this)))
            ci.cancel();
    }
    @Inject(method = "randomTeleport(DDDZLnet/minecraft/world/item/ItemStack;)Z", at = @At("HEAD"), cancellable = true)
    private void academy$guardRandomTeleport(double ignoredX, double ignoredY, double ignoredZ, boolean ignoredShowParticles,
            ItemStack ignoredConsumedStack, CallbackInfoReturnable<Boolean> cir) {
        if (SpatialInterference.blocksTeleport(LivingEntity.class.cast(this))) {
            cir.setReturnValue(false);
        }
    }

    @Unique
    private volatile VectorHealthLedger.@Nullable Entry academy$vectorHealth;

    @Override
    public VectorHealthLedger.@Nullable Entry academy$getVectorHealth() {
        return academy$vectorHealth;
    }

    @Override
    public void academy$setVectorHealth(VectorHealthLedger.@Nullable Entry entry) {
        academy$vectorHealth = entry;
    }
    @WrapMethod(method = "hurtServer")
    private boolean academy$observeDamage(ServerLevel level, DamageSource source, float amount,
                                           Operation<Boolean> original) {
        var entity = LivingEntity.class.cast(this);
        if (!TrueDamageCompatibility.isHurtNotification(entity)
                && ActorVectorReflection.active(entity)) {
            amount = ActorVectorReflection.intercept(entity, source, amount);
            if (!(amount > 0)) return false;
        }
        float remaining = amount;
        boolean routeDispatch = !TrueDamageCompatibility.isHurtNotification(entity)
                && !HealthDamageObservations.isAcademyAttackActive()
                && (source instanceof SkillDamageSource || DamageTypes.isAcademyDamage(source));
        return routeDispatch
                ? HealthDamageObservations.dispatch(entity, source, remaining,
                        () -> original.call(level, source, remaining))
                : HealthDamageObservations.observe(entity, source, remaining,
                        () -> original.call(level, source, remaining));
    }

    @Inject(
            method = "hurtServer(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at = @At("HEAD"),
            cancellable = true
    )
    private void academy$routeDirectSkillDamage(
            ServerLevel level,
            DamageSource source,
            float damage,
            CallbackInfoReturnable<Boolean> cir
    ) {
        var victim = LivingEntity.class.cast(this);
        if (CategoryDamageRuntime.blocksOutgoingDamage(source)) {
            cir.setReturnValue(false);
            return;
        }
        if (TrueDamageCompatibility.isHurtProbe(victim, source)) {
            cir.setReturnValue(true);
            return;
        }
        if (victim instanceof ServerPlayer player && Flashing.Server.isDashInvulnerable(player)) {
            cir.setReturnValue(false);
            return;
        }
        if (source.is(DamageTypeTags.IS_FALL)
                && TimedSkillEffectRuntime.maxValueForTarget(
                victim.getUUID(),
                Skills.AREA_TELEPORT_SELECT.get(),
                "fall_protection",
                level.getGameTime()) > 0.0f) {
            victim.resetFallDistance();
            cir.setReturnValue(false);
            return;
        }
        if (source.getEntity() instanceof LivingEntity attacker
                && attacker != victim
                && MentalControlRuntime.damageDecision(attacker, victim) == AttackDecision.DENY) {
            cir.setReturnValue(false);
            return;
        }
        if (LivingEntity.class.cast(this) instanceof Player player && DamageTypes.isImmunePlayer(player, source)) {
            cir.setReturnValue(false);
            return;
        }
        if (source instanceof SkillDamageSource skillSource && DamageTypes.usesDirectActuallyHurt(source)) {
            cir.setReturnValue(SkillDamageUtil.applyDirectFromHurtServer(
                    level,
                    LivingEntity.class.cast(this),
                    skillSource,
                    damage
            ));
        } else if (AtmosphereShield.Server.negateDamage(victim, source, damage)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(
            method = "hasLineOfSight(Lnet/minecraft/world/entity/Entity;)Z",
            at = @At("HEAD"),
            cancellable = true
    )
    private void academy$filterMentalPerceptionLineOfSight(
            Entity target,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (target instanceof LivingEntity living
                && !MentalPerceptionApi.canPerceive(LivingEntity.class.cast(this), living)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "canAttack", at = @At("HEAD"), cancellable = true)
    private void academy$allowMentalControlTarget(
            LivingEntity target,
            CallbackInfoReturnable<Boolean> cir
    ) {
        var decision = MentalControlRuntime.attackDecision(LivingEntity.class.cast(this), target);
        if (decision == AttackDecision.ALLOW) cir.setReturnValue(true);
        if (decision == AttackDecision.DENY) cir.setReturnValue(false);
    }

    @Inject(method = "travelRidden", at = @At("HEAD"), cancellable = true)
    private void academy$blockRiderInputDuringMentalStupor(
            Player ignoredController,
            Vec3 ignoredSelfInput,
            CallbackInfo ci
    ) {
        if (LivingEntity.class.cast(this) instanceof Mob mob && MentalControlRuntime.isFrozen(mob)) {
            mob.travel(Vec3.ZERO);
            ci.cancel();
        }
    }

    @ModifyVariable(method = "setHealth", at = @At("HEAD"), argsOnly = true)
    private float academy$protectVectorReflectionHealth(float health) {
        var entity = LivingEntity.class.cast(this);
        if (EntityExecutionService.isTerminal(entity) || EntityDeathRuntime.isLethal(entity)) return 0;
        health = PlayerAttributeRuntime.modifyHealthWrite(entity, health);
        health = OutputControl.modifyHealthWrite(entity, health);
        if (LivingEntity.class.cast(this) instanceof ServerPlayer player
                && VectorReflection.Server.usesFullInstanceProtection(player)) {
            VectorHealthLedger.arm(player);
            return VitalSuppressionService.clampHealthWrite(entity, health);
        }
        if (entity.level().isClientSide() && VectorHealthLedger.isArmed(entity)) {
            return VitalSuppressionService.clampHealthWrite(entity, health);
        }
        if (VectorHealthLedger.hasGuard(entity)) health = VectorHealthLedger.boundGuardSubmission(entity, health);
        if (entity instanceof ServerPlayer player && health <= 0.0f
                && WingSurvivalRuntime.tryInterceptLethal(player)) {
            health = WingSurvivalRuntime.isBerserk(player)
                    ? Math.max(WingSurvivalRuntime.BLACK_HEALTH_FLOOR, health)
                    : player.getMaxHealth();
        }
        health = SurvivalDefense.clampHealthWrite(entity, health);
        return VitalSuppressionService.clampHealthWrite(entity, EntityControlApi.clampHealthWrite(entity, health));
    }

    @WrapOperation(
            method = "setHealth",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/network/syncher/SynchedEntityData;set(Lnet/minecraft/network/syncher/EntityDataAccessor;Ljava/lang/Object;)V"
            )
    )
    private void academy$limitVectorDeviationHealthDataWrite(SynchedEntityData data,
                                                            EntityDataAccessor<?> accessor, Object value,
                                                            Operation<Void> original) {
        var entity = LivingEntity.class.cast(this);
        if (value instanceof Float requested) {
            if (entity instanceof ServerPlayer player && !EntityExecutionService.isTerminal(entity)) {
                requested = VectorDeviation.Server.limitHealthWrite(player, player.getHealth(), requested);
            }
            value = VitalSuppressionService.clampHealthWrite(entity, requested);
        }
        original.call(data, accessor, value);
    }

    @WrapMethod(method = "actuallyHurt")
    private void academy$blockElectricalHurt(ServerLevel level, DamageSource source, float amount,
                                             Operation<Void> original) {
        var entity = LivingEntity.class.cast(this);
        if (ActorVectorReflection.active(entity)) {
            amount = ActorVectorReflection.intercept(entity, source, amount);
            if (!(amount > 0)) return;
        }
        float remaining = amount;
        if (!CategoryDamageRuntime.blocksOutgoingDamage(source)) {
            HealthDamageObservations.observe(
                    entity, source, remaining, () -> original.call(level, source, remaining));
        }
    }

    @Inject(
            method = "actuallyHurt(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;F)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void academy$beginDamageContext(ServerLevel level, DamageSource source, float damage, CallbackInfo ci) {
        if (LivingEntity.class.cast(this) instanceof Player player && DamageTypes.isImmunePlayer(player, source)) {
            ci.cancel();
            return;
        }
        if (LivingEntity.class.cast(this) instanceof ServerPlayer player) {
            if (VectorReflection.Server.usesFullInstanceProtection(player)) {
                var reflection = VectorReflection.Server.hurtServer(player, level, source, damage);
                if (reflection.getLeft()) {
                    ci.cancel();
                    var remaining = reflection.getRight();
                    if (!VectorReflection.Server.usesFullInstanceProtection(player)
                            && remaining > 0.0f && Float.isFinite(remaining)) {
                        ((LivingEntityDamageInvoker) this)
                                .academy$actuallyHurt(level, source, remaining);
                    }
                    return;
                }
                if (VectorReflection.Server.usesFullInstanceProtection(player)) {
                    ci.cancel();
                    return;
                }
            }
            VectorDeviation.Server.pushHealthReductionContext(player, source);
        }
        PlayerAttributeRuntime.pushDamageContext(source);
        OutputControl.pushDamageContext(source);
    }

    @Inject(
            method = "actuallyHurt(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;F)V",
            at = @At("RETURN")
    )
    private void academy$endDamageContext(ServerLevel ignoredLevel, DamageSource source, float ignoredDamage, CallbackInfo ignoredCi) {
        OutputControl.popDamageContext();
        PlayerAttributeRuntime.popDamageContext();
        if (LivingEntity.class.cast(this) instanceof ServerPlayer player) {
            VectorDeviation.Server.popHealthReductionContext(player, source);
        }
    }

    @Inject(method = "getHealth", at = @At("RETURN"), cancellable = true)
    private void academy$protectVectorReflectionHealthRead(CallbackInfoReturnable<Float> cir) {
        var entity = LivingEntity.class.cast(this);
        if (EntityDeathRuntime.isLethal(entity)) {
            cir.setReturnValue(0.0f);
            return;
        }
        if (VitalSuppressionService.isRawRead(entity)) return;
        float protectedHealth = VitalSuppressionService.protectedHealth(entity);
        if (!Float.isNaN(protectedHealth)) {
            cir.setReturnValue(protectedHealth);
            return;
        }
        var guarded = EntityControlApi.applyHealthReadGuards(
                entity,
                cir.getReturnValue()
        );
        guarded = SurvivalDefense.applyHealthReadGuard(entity, guarded);
        float projected = VitalSuppressionService.projectedHealth(entity, guarded);
        cir.setReturnValue(Float.isFinite(projected) ? projected : guarded);
    }

    @Inject(method = "getMaxHealth", at = @At("RETURN"), cancellable = true)
    private void academy$applyTrueMaxHealthLock(CallbackInfoReturnable<Float> cir) {
        cir.setReturnValue(EntityControlApi.applyMaxHealthReadGuard(
                LivingEntity.class.cast(this),
                cir.getReturnValue()
        ));
    }

    @Inject(method = "isDeadOrDying", at = @At("RETURN"), cancellable = true)
    private void academy$protectVectorReflectionDyingState(CallbackInfoReturnable<Boolean> cir) {
        var entity = LivingEntity.class.cast(this);
        if (EntityExecutionService.isTerminal(entity) || EntityDeathRuntime.isLethal(entity)) {
            cir.setReturnValue(true);
            return;
        }
        float protectedHealth = VitalSuppressionService.protectedHealth(entity);
        if (!Float.isNaN(protectedHealth)) {
            cir.setReturnValue(protectedHealth <= 0.0f);
            return;
        }
        if (SurvivalDefense.protects(entity, SurvivalDefenseAspect.DEATH_STATE)
                || LivingEntity.class.cast(this) instanceof ServerPlayer player
                && VectorReflection.Server.shouldForceAlive(player)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "isAlive", at = @At("RETURN"), cancellable = true)
    private void academy$protectVectorReflectionLivingAlive(CallbackInfoReturnable<Boolean> cir) {
        var entity = LivingEntity.class.cast(this);
        if (EntityExecutionService.isTerminal(entity) || EntityDeathRuntime.isLethal(entity)) {
            cir.setReturnValue(false);
            return;
        }
        float protectedHealth = VitalSuppressionService.protectedHealth(entity);
        if (!Float.isNaN(protectedHealth)) {
            cir.setReturnValue(protectedHealth > 0.0f);
            return;
        }
        if (SurvivalDefense.protects(entity, SurvivalDefenseAspect.DEATH_STATE)
                || LivingEntity.class.cast(this) instanceof ServerPlayer player
                && VectorReflection.Server.shouldForceAlive(player)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "remove", at = @At("HEAD"), cancellable = true)
    private void academy$protectVectorReflectionLivingRemoval(
            Entity.RemovalReason reason,
            CallbackInfo ci
    ) {
        var entity = LivingEntity.class.cast(this);
        if (EntityExecutionService.isTerminal(entity) || EntityExecutionService.isDeathCommit(entity)) return;
        if ((SurvivalDefense.protects(entity, SurvivalDefenseAspect.REMOVAL)
                || entity instanceof ServerPlayer player
                && VectorReflection.Server.usesFullInstanceProtection(player))
                && reason != Entity.RemovalReason.CHANGED_DIMENSION
                && reason != Entity.RemovalReason.UNLOADED_WITH_PLAYER
                && reason != Entity.RemovalReason.UNLOADED_TO_CHUNK) {
            ci.cancel();
        }
    }

    @Inject(method = "kill", at = @At("HEAD"), cancellable = true)
    private void academy$protectVectorReflectionLivingKill(ServerLevel ignoredLevel, CallbackInfo ci) {
        var entity = LivingEntity.class.cast(this);
        if (EntityExecutionService.isTerminal(entity) || EntityExecutionService.isDeathCommit(entity)) return;
        if (SurvivalDefense.protects(entity, SurvivalDefenseAspect.DEATH_STATE)) {
            SurvivalDefense.repairNow(entity);
            ci.cancel();
        } else if (entity instanceof ServerPlayer player
                && WingSurvivalRuntime.tryInterceptLethal(player)) {
            ci.cancel();
        } else if (entity instanceof ServerPlayer player
                && VectorReflection.Server.usesFullInstanceProtection(player)) {
            VectorReflection.Server.maintainProtection(player);
            ci.cancel();
        }
    }

    @Inject(method = "die", at = @At("HEAD"), cancellable = true)
    private void academy$protectVectorReflectionDeath(DamageSource ignoredSource, CallbackInfo ci) {
        var entity = LivingEntity.class.cast(this);
        if (EntityExecutionService.isTerminal(entity) || EntityExecutionService.isDeathCommit(entity)) return;
        if (SurvivalDefense.protects(entity, SurvivalDefenseAspect.DEATH_STATE)) {
            SurvivalDefense.repairNow(entity);
            ci.cancel();
        } else if (entity instanceof ServerPlayer player
                && WingSurvivalRuntime.tryInterceptLethal(player)) {
            ci.cancel();
        } else if (entity instanceof ServerPlayer player
                && VectorReflection.Server.usesFullInstanceProtection(player)) {
            VectorReflection.Server.maintainProtection(player);
            ci.cancel();
        }
    }

    @Inject(method = "tickDeath", at = @At("HEAD"), cancellable = true)
    private void academy$protectSurvivalDefenseDeathTick(CallbackInfo ci) {
        var entity = LivingEntity.class.cast(this);
        if (EntityExecutionService.isTerminal(entity) || EntityExecutionService.isDeathCommit(entity)
                || EntityDeathRuntime.isLethal(entity)) return;
        if (!SurvivalDefense.protects(entity, SurvivalDefenseAspect.DEATH_STATE)) return;
        SurvivalDefense.repairNow(entity);
        ci.cancel();
    }

    @Inject(
            method = "addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z",
            at = @At("HEAD"),
            cancellable = true
    )
    private void academy$protectVectorReflectionEffect(
            MobEffectInstance effect,
            Entity ignoredSource,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (effect != null && VectorDefenseProtection.blocksEffect(LivingEntity.class.cast(this), effect)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(
            method = "forceAddEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void academy$protectVectorReflectionForcedEffect(
            MobEffectInstance effect,
            Entity ignoredSource,
            CallbackInfo ci
    ) {
        if (effect != null && VectorDefenseProtection.blocksEffect(LivingEntity.class.cast(this), effect)) {
            ci.cancel();
        }
    }

    @Inject(method = "hasEffect", at = @At("RETURN"), cancellable = true)
    private void academy$protectVectorReflectionHasEffect(
            Holder<MobEffect> effect,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (cir.getReturnValue()
                && VectorDefenseProtection.blocksEffect(LivingEntity.class.cast(this), new MobEffectInstance(effect))) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "getEffect", at = @At("RETURN"), cancellable = true)
    private void academy$protectVectorReflectionGetEffect(
            Holder<MobEffect> ignoredEffect,
            CallbackInfoReturnable<@Nullable MobEffectInstance> cir
    ) {
        var instance = cir.getReturnValue();
        if (instance != null && VectorDefenseProtection.blocksEffect(LivingEntity.class.cast(this), instance)) {
            cir.setReturnValue(null);
        }
    }

    @Inject(method = "knockback", at = @At("HEAD"), cancellable = true)
    private void academy$protectVectorReflectionKnockback(
            double ignoredPower,
            double ignoredX,
            double ignoredZ,
            DamageSource ignoredSource,
            float ignoredDamage,
            boolean ignoredComesFromEffect,
            CallbackInfo ci
    ) {
        if (LivingEntity.class.cast(this) instanceof ServerPlayer player
                && (VectorDefenseProtection.usesFilterBackedProtection(player)
                || AtmosphereShield.Server.isActive(player)
                || DefenseFeedbackSuppression.isSuppressed(player))) {
            ci.cancel();
        }
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void academy$quantumHealthFluctuation(CallbackInfo ignoredCi) {
        var entity = LivingEntity.class.cast(this);
        QuantumUtil.quantumHealthFluctuation(entity);
        EntityControlApi.tick(entity);
    }

    @Inject(method = "setHealth", at = @At("HEAD"), cancellable = true)
    private void academy$protectFlashingHealth(float amount, CallbackInfo ci) {
        if (EntityExecutionService.isTerminal(LivingEntity.class.cast(this))) return;
        if (LivingEntity.class.cast(this) instanceof ServerPlayer player
                && Flashing.Server.blocksNegativeHealthWrite(player, amount)) {
            ci.cancel();
        }
    }

    @Inject(method = "heal", at = @At("HEAD"), cancellable = true)
    private void academy$applyVitalHealingLimit(float amount, CallbackInfo ci) {
        var entity = LivingEntity.class.cast(this);
        if (EntityExecutionService.isTerminal(entity) || VitalSuppressionService.isSuppressed(entity)
                || EntityControlApi.handleHeal(entity, amount)) {
            ci.cancel();
        }
    }

    @Inject(method = "animateHurt", at = @At("HEAD"), cancellable = true)
    private void academy$protectVectorHurtAnimation(float ignoredDirection, CallbackInfo ci) {
        var entity = LivingEntity.class.cast(this);
        if (entity instanceof ServerPlayer player
                && (VectorReflection.Server.usesFullInstanceProtection(player) || DefenseFeedbackSuppression.isSuppressed(player))) {
            entity.hurtTime = 0;
            entity.hurtDuration = 0;
            entity.hurtMarked = false;
            ci.cancel();
        } else if (DefenseFeedbackSuppression.isHurtFeedbackSuppressed(entity)) {
            ci.cancel();
        }
    }

    @Inject(method = "handleDamageEvent", at = @At("HEAD"), cancellable = true)
    private void academy$protectVectorDamageEvent(DamageSource ignoredSource, CallbackInfo ci) {
        var entity = LivingEntity.class.cast(this);
        if (entity instanceof ServerPlayer player
                && (VectorReflection.Server.usesFullInstanceProtection(player) || DefenseFeedbackSuppression.isSuppressed(player))) {
            VectorReflection.Server.maintainProtection(player);
            ci.cancel();
        } else if (DefenseFeedbackSuppression.isHurtFeedbackSuppressed(entity)) {
            ci.cancel();
        }
    }

    @Inject(method = {"playHurtSound", "playSecondaryHurtSound"}, at = @At("HEAD"), cancellable = true)
    private void academy$suppressDefenseHurtSound(DamageSource ignoredSource, CallbackInfo ci) {
        if (DefenseFeedbackSuppression.isHurtFeedbackSuppressed(LivingEntity.class.cast(this))) {
            ci.cancel();
        }
    }

    @Inject(
            method = "hurtServer(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at = @At("TAIL")
    )
    private void academy$clearSuppressedHurtState(
            ServerLevel ignoredLevel,
            DamageSource ignoredSource,
            float ignoredDamage,
            CallbackInfoReturnable<Boolean> ignoredCir
    ) {
        var entity = LivingEntity.class.cast(this);
        if (DefenseFeedbackSuppression.isHurtFeedbackSuppressed(entity)) {
            entity.hurtTime = 0;
            entity.hurtDuration = 0;
            if (DefenseFeedbackSuppression.isSuppressed(entity)) entity.hurtMarked = false;
        }
    }

    @WrapOperation(method = "hurtServer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;onDamageTaken(Lnet/neoforged/neoforge/common/damagesource/DamageContainer;)V"))
    private void academy$deferDamageReceipt(LivingEntity entity,
            DamageContainer completion, Operation<Void> original) {
        HealthDamageObservations.recordDamageLifecycle(entity, completion.getSource());
        HealthDamageObservations.commitIntendedDamage(entity, completion.getSource());
        if (!HealthDamageObservations.deferDamageCompletion(entity, completion, true)) {
            original.call(entity, completion);
        }
    }

    @Inject(method = "die", at = @At("HEAD"), cancellable = true)
    private void academy$trackTrueDamageDeathEntry(DamageSource ignoredSource, CallbackInfo ci) {
        if (!EntityExecutionService.tryBeginDeathProcedure(LivingEntity.class.cast(this))) {
            ci.cancel();
        }
    }

    @Inject(method = "die", at = @At("TAIL"))
    private void academy$recordCompletedDeath(DamageSource ignoredSource, CallbackInfo ignoredCi) {
        var entity = LivingEntity.class.cast(this);
        EntityDeathRuntime.onVanillaDeathCompleted(entity);
    }

    @WrapOperation(method = "die", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/common/CommonHooks;onLivingDeath(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/damagesource/DamageSource;)Z"))
    private boolean academy$commitExecutionDeath(LivingEntity entity, DamageSource source,
                                                 Operation<Boolean> original) {
        EntityExecutionService.onDeathEvent(entity);
        if (EntityDeathRuntime.deferDeathNotification(entity)
                || HealthDamageObservations.deferDeathNotification(entity, source)) return false;
        boolean canceled = original.call(entity, source);
        EntityDeathRuntime.onVanillaDeathEvent(entity, canceled);
        return canceled;
    }

    @Inject(method = "dropAllDeathLoot", at = @At("HEAD"), cancellable = true)
    private void academy$trackExecutionDeathLoot(ServerLevel ignoredLevel, DamageSource ignoredSource, CallbackInfo ci) {
        var entity = LivingEntity.class.cast(this);
        if (!EntityExecutionService.tryBeginDeathLoot(entity)
                || !EntityDeathRuntime.tryBeginDeathLoot(entity)) ci.cancel();
    }

    @Inject(method = "die", at = @At("TAIL"))
    private void academy$onSkillKill(DamageSource source, CallbackInfo ignoredCi) {
        var entity = LivingEntity.class.cast(this);
        if (((LivingEntityDamageInvoker) entity).academy$isDead() && !EntityDeathRuntime.isLethal(entity)) {
            EntityDeathRuntime.notifySkillKill(entity, source);
        }
    }

    @Inject(method = "canBeAffected", at = @At("HEAD"), cancellable = true)
    private void academy$protectVectorReflectionEffectApplicability(
            MobEffectInstance effect,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (effect != null && VectorDefenseProtection.blocksEffect(LivingEntity.class.cast(this), effect)) {
            cir.setReturnValue(false);
        }
    }

    @ModifyVariable(method = "heal", at = @At("HEAD"), argsOnly = true)
    private float academy$applyProficiencyHealingReduction(float amount) {
        var target = LivingEntity.class.cast(this);
        return FleshRipping.Server.adjustHealing(target,
                BloodflowReverse.Server.adjustHealing(target, amount));
    }
}
