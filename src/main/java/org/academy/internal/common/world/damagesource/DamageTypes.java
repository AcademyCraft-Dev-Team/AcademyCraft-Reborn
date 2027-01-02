package org.academy.internal.common.world.damagesource;

import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.registries.Registries;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.damage.AbilityDamageProfile;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.AcademyCraft;
import org.academy.api.common.damage.DamageSettlement;
import org.academy.api.common.damage.AsphyxiationDamageSource;
import org.academy.api.common.damage.LawDetonationDamageSource;
import org.academy.api.common.damage.TrueHealthDamageSource;
import org.jspecify.annotations.Nullable;

import java.util.Set;

public final class DamageTypes {
    public static final ResourceKey<DamageType> RAILGUN = ResourceKey.create(Registries.DAMAGE_TYPE, AcademyCraft.academy("railgun"));
    public static final ResourceKey<DamageType> AERO_DAMAGE = create("aerodamage");
    public static final ResourceKey<DamageType> LAMINAR_CUT = create("laminar_cut");
    public static final ResourceKey<DamageType> VACUUM_SUFFOCATION = create("vacuum_suffocation");
    public static final ResourceKey<DamageType> ADIABATIC_COMPRESSION = create("adiabatic_compression");
    public static final ResourceKey<DamageType> DM_DAMAGE = create("dmdamage");
    public static final ResourceKey<DamageType> ELECTRO_DAMAGE = create("electrodamage");
    public static final ResourceKey<DamageType> MELT_DAMAGE = create("meltdamage");
    public static final ResourceKey<DamageType> SPACE_DAMAGE = create("spacedamage");
    public static final ResourceKey<DamageType> VEC = create("vec");
    public static final ResourceKey<DamageType> CTA = create("cta");
    public static final ResourceKey<DamageType> ZERO_DIMENSION_POINT = create("zero_dimension_point");
    public static final ResourceKey<DamageType> MENTAL_DAMAGE = create("mentaldamage");

    private static final Set<ResourceKey<DamageType>> ACADEMY_DAMAGE_TYPES = Set.of(
            RAILGUN, AERO_DAMAGE, LAMINAR_CUT, VACUUM_SUFFOCATION, ADIABATIC_COMPRESSION,
            DM_DAMAGE, ELECTRO_DAMAGE, MELT_DAMAGE, SPACE_DAMAGE, VEC, CTA, ZERO_DIMENSION_POINT, MENTAL_DAMAGE
    );
    private static final Set<ResourceKey<DamageType>> DIRECT_ACTUALLY_HURT_TYPES = Set.of(
            MELT_DAMAGE, SPACE_DAMAGE, VEC, CTA, ZERO_DIMENSION_POINT, MENTAL_DAMAGE,
            VACUUM_SUFFOCATION, ADIABATIC_COMPRESSION
    );
    private static final Set<ResourceKey<DamageType>> VERIFIED_TRUE_HEALTH_TYPES = Set.of(
            VEC, CTA, ZERO_DIMENSION_POINT
    );

    private DamageTypes() {
    }

    public static boolean isBuiltInType(ResourceKey<DamageType> type) {
        return ACADEMY_DAMAGE_TYPES.contains(type);
    }

    public static boolean isAcademyDamage(@Nullable DamageSource source) {
        return source != null && (ACADEMY_DAMAGE_TYPES.stream().anyMatch(source::is) || AbilityDamageProfiles.find(source).isPresent());
    }

    public static boolean usesResistanceBackdoor(@Nullable DamageSource source) {
        return TrueHealthDamageSource.matches(source)
                || source instanceof ReflectedSkillDamageSource reflected && reflected.verifiedElectro()
                || source instanceof LawDetonationDamageSource
                || source instanceof AsphyxiationDamageSource
                || source != null && (source.is(VEC) || source.is(CTA) || source.is(ZERO_DIMENSION_POINT))
                || AbilityDamageProfiles.uses(source, DamageSettlement.TRUE_HEALTH);
    }

    public static boolean bypassesAbsorption(@Nullable DamageSource source) {
        return source != null && (source.is(SPACE_DAMAGE) || source.is(MENTAL_DAMAGE)
                || AbilityDamageProfiles.find(source).map(AbilityDamageProfile::bypassAbsorption).orElse(false));
    }

    public static boolean usesDirectActuallyHurt(ResourceKey<DamageType> type) {
        return DIRECT_ACTUALLY_HURT_TYPES.contains(type) || AbilityDamageProfiles.uses(type, DamageSettlement.DIRECT)
                || AbilityDamageProfiles.uses(type, DamageSettlement.TRUE_HEALTH);
    }

    public static final class FullLaminarCut extends SkillDamageSource {
        public FullLaminarCut(ServerPlayer player, Skill skill) {
            super(player.level().registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(LAMINAR_CUT),
                    player, player, skill);
        }

        @Override
        public boolean is(TagKey<DamageType> tag) {
            return tag == DamageTypeTags.BYPASSES_ARMOR || super.is(tag);
        }
    }

    public static boolean usesDirectActuallyHurt(@Nullable DamageSource source) {
        return TrueHealthDamageSource.matches(source)
                || source instanceof ReflectedSkillDamageSource reflected && reflected.verifiedElectro()
                || source instanceof LawDetonationDamageSource
                || source instanceof AsphyxiationDamageSource
                || source instanceof FullLaminarCut
                || source != null && DIRECT_ACTUALLY_HURT_TYPES.stream().anyMatch(source::is)
                || AbilityDamageProfiles.uses(source, DamageSettlement.DIRECT)
                || AbilityDamageProfiles.uses(source, DamageSettlement.TRUE_HEALTH);
    }

    public static boolean usesVerifiedTrueHealth(ResourceKey<DamageType> type) {
        return VERIFIED_TRUE_HEALTH_TYPES.contains(type) || AbilityDamageProfiles.uses(type, DamageSettlement.TRUE_HEALTH);
    }

    public static boolean usesVerifiedTrueHealth(@Nullable DamageSource source) {
        return TrueHealthDamageSource.matches(source)
                || source instanceof ReflectedSkillDamageSource reflected && reflected.verifiedElectro()
                || source instanceof LawDetonationDamageSource
                || source instanceof AsphyxiationDamageSource
                || source != null && VERIFIED_TRUE_HEALTH_TYPES.stream().anyMatch(source::is)
                || AbilityDamageProfiles.uses(source, DamageSettlement.TRUE_HEALTH);
    }

    public static boolean isImmunePlayer(@Nullable Player player, DamageSource source) {
        return player != null && isAcademyDamage(source) && (player.isCreative() || player.isSpectator());
    }

    public static boolean isImmunePlayer(@Nullable Player player) {
        return player != null && (player.isCreative() || player.isSpectator());
    }

    private static ResourceKey<DamageType> create(String name) {
        return ResourceKey.create(Registries.DAMAGE_TYPE, AcademyCraft.academy(name));
    }
}
