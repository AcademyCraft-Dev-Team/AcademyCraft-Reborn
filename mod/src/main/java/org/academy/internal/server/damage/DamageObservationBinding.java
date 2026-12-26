package org.academy.internal.server.damage;

import org.academy.internal.common.world.damagesource.*;
import org.academy.internal.common.ability.program.ProgramDamage;
import org.academy.internal.common.ability.accelerator.reflection.ActorVectorReflection;
import org.academy.api.server.damage.HealthDamageObservations;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import org.academy.internal.common.entitycontrol.EntityControlApi;
import org.academy.internal.common.entitycontrol.TrueHealthOffsetRuntime;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.authority.CallerAuthority;
import org.academy.internal.common.world.damagesource.TrueDamageCompatibility;
import org.academy.internal.server.entity.CommittedDeathNotifications;


public final class DamageObservationBinding implements HealthDamageObservations.Provider {
    @Override
    public java.util.Optional<Boolean> reduceSkill(LivingEntity subject, DamageSource source, float amount) {
        if (DamageTypes.usesVerifiedTrueHealth(source)) return java.util.Optional.empty();
        return ProgramDamage.reduceSkill(subject, source, amount);
    }

    @Override
    public boolean bypassesAbsorption(DamageSource source) {
        return DamageTypes.bypassesAbsorption(source);
    }

    @Override
    public boolean isAcademyDamage(DamageSource source) {
        return DamageTypes.isAcademyDamage(source);
    }

    @Override
    public void post(LivingEntity target, DamageSource source) {
        CommittedDeathNotifications.post(target, source);
    }

    @Override
    public void completeProjectedDamage(LivingEntity subject, DamageSource source, float damage, float total) {
        SkillDamageUtil.completeProjectedDamage(subject, source, damage, total);
    }

    @Override
    public void completeDamageFeedback(LivingEntity subject, DamageSource source, boolean died) {
        SkillDamageUtil.completeDamageFeedback(subject, source, died);
    }

    @Override
    public void complete(LivingEntity subject, DamageContainer completion, boolean notifyTaken) {
        DamageCompletionDeclaration.complete(subject, completion, notifyTaken);
    }

    @Override
    public boolean protectedInstance(LivingEntity subject) {
        return ActorVectorReflection.protectedInstance(subject);
    }

    @Override
    public boolean permitsLethal(DamageSource source, LivingEntity actor, LivingEntity target) {
        return ProgramDamage.permitsLethal(source, actor, target);
    }

    @Override
    public float effectiveHealth(LivingEntity subject) {
        return TrueHealthOffsetRuntime.effectiveHealth(subject);
    }

    @Override
    public boolean installIntent(LivingEntity subject, float remaining) {
        return TrueHealthOffsetRuntime.installIntent(subject, remaining);
    }

    @Override
    public boolean overridesHealth(LivingEntity subject) {
        return TrueHealthOffsetRuntime.overridesHealth(subject);
    }

    @Override
    public boolean isHurtNotification(LivingEntity subject) {
        return TrueDamageCompatibility.isHurtNotification(subject);
    }

    @Override
    public String describeTrueHealthLocator(LivingEntity subject) {
        return EntityControlApi.describeTrueHealthLocator(subject);
    }

    @Override
    public boolean admitsVector() {
        return CallerAuthority.after(HealthDamageObservations.class, "recordVectorAdmission").isOriginalClass(VectorReflection.Server.class);
    }

    @Override
    public boolean admitsCompletion() {
        return CallerAuthority.after(HealthDamageObservations.class, "recordDeathCompleted").isAcademy();
    }

    @Override
    public boolean admitsIntent() {
        return CallerAuthority.after(HealthDamageObservations.class, "projectTrueHealthIntent").isOriginalClass(CTAEntityActuallyHurt.class);
    }
}
