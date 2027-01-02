package org.academy.api.common.damage;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.common.ability.Skill;
import org.jspecify.annotations.Nullable;

public class SkillDamageSource extends DamageSource {

    private final Skill skill;
    private final int electricalChargePoints;
    private final boolean canMarkHostility;

    protected SkillDamageSource(Holder<DamageType> type, @Nullable Entity directEntity, @Nullable Entity causingEntity, Skill skill) {
        this(type, directEntity, causingEntity, skill, -1);
    }

    protected SkillDamageSource(Holder<DamageType> type, @Nullable Entity directEntity,
                                @Nullable Entity causingEntity, Skill skill, int electricalChargePoints) {
        this(type, directEntity, causingEntity, skill, electricalChargePoints, true);
    }

    private SkillDamageSource(Holder<DamageType> type, @Nullable Entity directEntity,
                              @Nullable Entity causingEntity, Skill skill, int electricalChargePoints,
                              boolean canMarkHostility) {
        super(type, directEntity, causingEntity);
        this.skill = skill;
        this.electricalChargePoints = electricalChargePoints;
        this.canMarkHostility = canMarkHostility;
    }

    public static SkillDamageSource of(LivingEntity actor, Skill skill) {
        if (actor instanceof ServerPlayer player) return of(player, skill);
        var type = SkillDamageTypeResolver.resolve(skill);
        return type == null ? from(actor.damageSources().mobAttack(actor), skill) : of(actor, skill, type);
    }

    public static SkillDamageSource of(ServerPlayer player, Skill skill) {
        var categoryType = SkillDamageTypeResolver.resolve(skill);
        if (categoryType != null) return of(player, skill, categoryType);
        var original = player.damageSources().playerAttack(player);
        return new SkillDamageSource(original.typeHolder(), original.getDirectEntity(), original.getEntity(), skill);
    }

    public static SkillDamageSource ofDirect(
            ServerPlayer player,
            Skill skill,
            Entity directEntity
    ) {
        if (directEntity == null) throw new IllegalArgumentException("directEntity cannot be null");
        var categoryType = SkillDamageTypeResolver.resolve(skill);
        if (categoryType != null) {
            var registry = player.level().registryAccess()
                    .lookupOrThrow(Registries.DAMAGE_TYPE);
            return new SkillDamageSource(
                    registry.getOrThrow(categoryType), directEntity, player, skill);
        }
        var original = player.damageSources().playerAttack(player);
        return new SkillDamageSource(
                original.typeHolder(), directEntity, player, skill);
    }

    public static SkillDamageSource of(ServerPlayer player, Skill skill, ResourceKey<DamageType> typeKey) {
        var registry = player.level().registryAccess()
                .lookupOrThrow(Registries.DAMAGE_TYPE);
        Holder<DamageType> typeHolder = registry.getOrThrow(typeKey);
        return new SkillDamageSource(typeHolder, player, player, skill);
    }

    public static SkillDamageSource of(LivingEntity actor, Skill skill,
                                       ResourceKey<DamageType> typeKey) {
        var type = actor.level().registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(typeKey);
        return new SkillDamageSource(type, actor, actor, skill);
    }

    public static SkillDamageSource from(DamageSource original, Skill skill) {
        var categoryType = SkillDamageTypeResolver.resolve(skill);
        var copy = categoryType != null && original.getEntity() instanceof ServerPlayer player
                ? of(player, skill, categoryType)
                : new SkillDamageSource(original.typeHolder(), original.getDirectEntity(), original.getEntity(), skill);
        return original instanceof SkillDamageSource source && !source.canMarkHostility()
                ? copy.withoutHostilityMark() : copy;
    }

    public SkillDamageSource withDamageType(Holder<DamageType> type) {
        return new SkillDamageSource(type, getDirectEntity(), getEntity(), skill, electricalChargePoints, canMarkHostility());
    }

    public SkillDamageSource withElectricalChargePoints(int points) {
        if (points < 0) throw new IllegalArgumentException("Charge points must be non-negative");
        return new SkillDamageSource(typeHolder(), getDirectEntity(), getEntity(), skill, points, canMarkHostility());
    }

    public SkillDamageSource withoutHostilityMark() {
        return new SkillDamageSource(typeHolder(), getDirectEntity(), getEntity(), skill, electricalChargePoints, false);
    }

    public boolean canMarkHostility() {
        return canMarkHostility;
    }

    public int electricalChargePoints() {
        return electricalChargePoints;
    }

    public Skill getSkill() {
        return skill;
    }
}
