package org.academy.internal.common.ability.shared.linear;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.common.ability.Skill;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.academy.internal.server.team.TeamRelations;
import org.jspecify.annotations.Nullable;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

public final class LinearAttackPayload {
    private final boolean preferPassengers;
    private final BiConsumer<LivingEntity, LinearSegment> segmentHitEffect;
    private final BiPredicate<Entity, LinearSegment> segmentContact;
    private final LivingEntity attacker;
    private final Skill skill;
    private final DamageSource outgoingDamageSource;
    private final float radius;
    private final DamageCalculator damageCalculator;
    private final DamageCalculator maximumHealthCalculator;
    private final Predicate<Entity> targetFilter;
    private final Predicate<Entity> outboundTargetFilter;
    private final Predicate<Entity> returnTargetFilter;
    private final HitEffect hitEffect;

    private LinearAttackPayload(Builder builder) {
        attacker = builder.attacker;
        skill = builder.skill;
        outgoingDamageSource = builder.outgoingDamageSource;
        radius = builder.radius;
        damageCalculator = builder.damageCalculator;
        maximumHealthCalculator = builder.maximumHealthCalculator;
        targetFilter = builder.targetFilter;
        outboundTargetFilter = builder.outboundTargetFilter;
        returnTargetFilter = builder.returnTargetFilter;
        hitEffect = builder.hitEffect;
        preferPassengers = builder.preferPassengers;
        segmentHitEffect = builder.segmentHitEffect;
        segmentContact = builder.segmentContact;
    }

    public static Builder builder(
            LivingEntity attacker,
            Skill skill,
            DamageSource outgoingDamageSource,
            float radius
    ) {
        return new Builder(attacker, skill, outgoingDamageSource, radius);
    }

    public LivingEntity attacker() {
        return attacker;
    }

    public Skill skill() {
        return skill;
    }

    public DamageSource outgoingDamageSource() {
        return outgoingDamageSource;
    }

    public float radius() {
        return radius;
    }

    public float damage(Entity target) {
        var damage = damageCalculator.calculate(target);
        return Float.isFinite(damage) ? Math.max(0.0f, damage) : 0.0f;
    }

    public float maximumHealthDamage(Entity target) {
        var value = maximumHealthCalculator.calculate(target);
        return Float.isFinite(value) ? Math.max(0.0f, value) : 0.0f;
    }

    boolean canTarget(@Nullable Entity target, boolean reflected, @Nullable LivingEntity reflector) {
        if (target == null || !target.isAlive() || !targetFilter.test(target)) return false;
        var effectiveAttacker = reflected ? reflector : attacker;
        if (effectiveAttacker instanceof ServerPlayer player && PvpSetting.shouldPrevent(player, target)) return false;
        if (reflected) {
            return reflector != null
                    && target != reflector
                    && !TeamRelations.areAllied(reflector, target)
                    && returnTargetFilter.test(target);
        }
        return target != attacker && outboundTargetFilter.test(target);
    }

    boolean contacts(Entity target, LinearSegment segment) {
        return segmentContact.test(target, segment);
    }

    boolean preferPassengers() {
        return preferPassengers;
    }

    void afterHit(Entity target, boolean reflected, boolean hurt, LinearSegment segment) {
        if (hurt && target instanceof LivingEntity living) segmentHitEffect.accept(living, segment);
        hitEffect.onHit(target, reflected, hurt);
    }

    @FunctionalInterface
    public interface DamageCalculator {
        float calculate(Entity target);
    }

    @FunctionalInterface
    public interface HitEffect {
        void onHit(Entity target, boolean reflected, boolean hurt);
    }

    public static final class Builder {
        private final LivingEntity attacker;
        private final Skill skill;
        private final DamageSource outgoingDamageSource;
        private final float radius;
        private DamageCalculator damageCalculator = unused -> 0.0f;
        private DamageCalculator maximumHealthCalculator = unused -> 0.0f;
        private Predicate<Entity> targetFilter = unused -> true;
        private Predicate<Entity> outboundTargetFilter = unused -> true;
        private Predicate<Entity> returnTargetFilter = unused -> true;
        private HitEffect hitEffect = (unused, unused2, unused3) -> {
        };
        private boolean preferPassengers;
        private BiConsumer<LivingEntity, LinearSegment> segmentHitEffect = (target, segment) -> {
        };
        private BiPredicate<Entity, LinearSegment> segmentContact = (unused, unused2) -> true;

        private Builder(
                LivingEntity attacker,
                Skill skill,
                DamageSource outgoingDamageSource,
                float radius
        ) {
            this.attacker = Objects.requireNonNull(attacker, "attacker");
            this.skill = Objects.requireNonNull(skill, "skill");
            this.outgoingDamageSource = Objects.requireNonNull(outgoingDamageSource, "outgoingDamageSource");
            if (!Float.isFinite(radius) || radius < 0.0f) {
                throw new IllegalArgumentException("radius must be finite and non-negative");
            }
            this.radius = radius;
        }

        public Builder damage(DamageCalculator damageCalculator) {
            this.damageCalculator = Objects.requireNonNull(damageCalculator, "damageCalculator");
            return this;
        }

        public Builder maximumHealthDamage(DamageCalculator calculator) {
            maximumHealthCalculator = Objects.requireNonNull(calculator, "calculator");
            return this;
        }

        public Builder targetFilter(Predicate<Entity> targetFilter) {
            this.targetFilter = Objects.requireNonNull(targetFilter, "targetFilter");
            return this;
        }

        public Builder outboundTargetFilter(Predicate<Entity> targetFilter) {
            outboundTargetFilter = Objects.requireNonNull(targetFilter, "targetFilter");
            return this;
        }

        public Builder returnTargetFilter(Predicate<Entity> targetFilter) {
            returnTargetFilter = Objects.requireNonNull(targetFilter, "targetFilter");
            return this;
        }

        public Builder segmentContact(BiPredicate<Entity, LinearSegment> contact) {
            segmentContact = Objects.requireNonNull(contact);
            return this;
        }

        public Builder preferPassengers(boolean preferPassengers) {
            this.preferPassengers = preferPassengers;
            return this;
        }

        public Builder onSegmentHurt(BiConsumer<LivingEntity, LinearSegment> effect) {
            segmentHitEffect = Objects.requireNonNull(effect);
            return this;
        }

        public Builder onHit(HitEffect hitEffect) {
            this.hitEffect = Objects.requireNonNull(hitEffect, "hitEffect");
            return this;
        }

        public LinearAttackPayload build() {
            return new LinearAttackPayload(this);
        }
    }
}
