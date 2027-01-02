package org.academy.internal.common.world.damagesource;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.common.damage.TrueHealthDamageSource;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.accelerator.reflection.compat.VectorRedirectKind;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.UUID;

public final class ReflectedSkillDamageSource extends SkillDamageSource
        implements VectorRedirectedDamageSourceInfo {
    private final int reflectionDepth;
    private final boolean verifiedElectro;
    @Nullable
    private final UUID originalAttackerId;

    private ReflectedSkillDamageSource(
            DamageSource original,
            LivingEntity reflector,
            Skill skill,
            int reflectionDepth,
            @Nullable UUID originalAttackerId
    ) {
        super(original.typeHolder(), reflector, reflector, skill,
                original instanceof SkillDamageSource skillSource ? skillSource.electricalChargePoints() : -1);
        this.reflectionDepth = reflectionDepth;
        verifiedElectro = original.is(DamageTypes.ELECTRO_DAMAGE) && TrueHealthDamageSource.matches(original);
        this.originalAttackerId = originalAttackerId;
    }

    public static ReflectedSkillDamageSource from(
            DamageSource original,
            LivingEntity reflector,
            Skill skill,
            @Nullable Entity originalAttacker
    ) {
        return from(original, reflector, skill, originalAttacker, 1);
    }

    public static ReflectedSkillDamageSource from(
            DamageSource original,
            LivingEntity reflector,
            Skill skill,
            @Nullable Entity originalAttacker,
            int reflectionDepth
    ) {
        Objects.requireNonNull(original, "original");
        Objects.requireNonNull(reflector, "reflector");
        Objects.requireNonNull(skill, "skill");
        return new ReflectedSkillDamageSource(
                original,
                reflector,
                skill,
                Math.max(1, reflectionDepth),
                originalAttacker == null ? null : originalAttacker.getUUID()
        );
    }

    boolean verifiedElectro() {
        return verifiedElectro;
    }

    public static boolean isReflected(DamageSource source) {
        return VectorRedirectedDamageSourceInfo.isRedirected(source);
    }

    @Override
    public boolean canMarkHostility() {
        return false;
    }

    public int reflectionDepth() {
        return reflectionDepth;
    }

    @Override
    public int redirectDepth() {
        return reflectionDepth;
    }

    public @Nullable UUID originalAttackerId() {
        return originalAttackerId;
    }

    @Override
    public VectorRedirectKind redirectKind() {
        return VectorRedirectKind.REFLECTION;
    }

    public LivingEntity reflector() {
        return (LivingEntity) Objects.requireNonNull(getEntity());
    }

    public boolean shouldTriggerSkillCallbacks() {
        if (!(reflector() instanceof ServerPlayer reflector)) return false;
        return AbilitySystemServer.getSystem(reflector)
                .isSkillLearned(reflector.getUUID(), getSkill().getKeyString());
    }
}
