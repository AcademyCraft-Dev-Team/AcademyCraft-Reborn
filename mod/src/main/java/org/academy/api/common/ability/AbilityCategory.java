package org.academy.api.common.ability;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.Util;
import net.minecraft.world.damagesource.DamageType;
import org.academy.api.common.ability.program.ProgramProfile;
import org.academy.api.common.damage.AbilityDamageProfile;
import org.academy.api.common.registries.Registries;
import org.academy.api.common.util.L10nUtil;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.jspecify.annotations.Nullable;

import java.util.*;

/**
 * 名称可以参考 <a href="https://toarumajutsunoindex.fandom.com/wiki/Category:Esper_Abilities">这里</a> 喵
 */
public abstract class AbilityCategory {
    public static final Codec<AbilityCategory> CODEC =
            Codec.INT.xmap(Registries.ABILITY_CATEGORIES::byIdOrThrow, Registries.ABILITY_CATEGORIES::getId);
    public static final StreamCodec<ByteBuf, AbilityCategory> STREAM_CODEC =
            ByteBufCodecs.idMapper(Registries.ABILITY_CATEGORIES);
    private final float probability;
    private final @Nullable AbilityFactorProfile developmentProfile;

    private Map<ResourceLocation, Skill> skills = new LinkedHashMap<>();
    private boolean sealed;

    public static final Codec<AbilityCategory> ID_CODEC = ResourceLocation.CODEC.flatXmap(
            id -> Registries.ABILITY_CATEGORIES.getHolder(id)
                    .map(holder -> DataResult.success(holder.value()))
                    .orElseGet(() -> DataResult.error(() -> "Unknown ability category " + id)),
            category -> DataResult.success(category.getKey()));

    public static Builder builder() {
        return new Builder();
    }

    public Optional<ResourceKey<DamageType>> getDefaultDamageType() {
        return Optional.empty();
    }

    public Optional<ResourceKey<AbilityDamageProfile>> getDefaultDamageProfile() {
        return Optional.empty();
    }

    public Optional<ProgramProfile> getProgramProfile() {
        return Optional.empty();
    }

    protected AbilityCategory(float probability) {
        this(probability, null);
    }

    protected AbilityCategory(float probability, @Nullable AbilityFactorProfile developmentProfile) {
        this.probability = probability;
        this.developmentProfile = developmentProfile;
    }

    public final void addSkill(Skill skill) {
        if (sealed) throw new IllegalStateException("Ability category is frozen: " + getKey());
        Objects.requireNonNull(skill, "skill");
        if (skill.getScope() != SkillScope.CATEGORY || skill.getCategory() != this) {
            throw new IllegalArgumentException("Skill belongs to another category: " + skill.getKey());
        }
        var previous = skills.putIfAbsent(skill.getKey(), skill);
        if (previous != null && previous != skill) {
            throw new IllegalStateException("Duplicate skill ID " + skill.getKey());
        }
    }

    public final void seal() {
        if (sealed) return;
        var sorted = new LinkedHashMap<ResourceLocation, Skill>();
        skills.values().stream().sorted(Comparator.comparingInt(Skill::getDisplayOrder)
                        .thenComparing(skill -> skill.getKey().toString()))
                .forEach(skill -> sorted.put(skill.getKey(), skill));
        skills = Collections.unmodifiableMap(sorted);
        sealed = true;
    }

    public final Collection<Skill> getSkills() {
        return Collections.unmodifiableCollection(skills.values());
    }

    public final float getProbability() {
        return probability;
    }

    public final Optional<AbilityFactorProfile> getDevelopmentProfile() {
        return Optional.ofNullable(developmentProfile);
    }

    public boolean supportsCommonSkills() {
        return true;
    }

    public Optional<AbilityResourceSpec> getResourceSpec() {
        return Optional.empty();
    }

    public ResourceLocation getKey() {
        return Objects.requireNonNull(Registries.ABILITY_CATEGORIES.getKey(this), "This ability category has not been registered.");
    }

    public float getProgIncrRate() {
        return 1.0f;
    }

    public abstract ResourceLocation getIcon();

    public abstract String getDisplayName();

    public String getDescriptionId() {
        return Util.makeDescriptionId("ability_category", getKey());
    }

    public static final class Builder {
        private @Nullable String translationKey;
        private @Nullable ResourceLocation icon;
        private float probability;
        private @Nullable AbilityFactorProfile development;
        private @Nullable AbilityResourceSpec resource;
        private boolean commonSkills = true;
        private @Nullable ResourceKey<DamageType> damageType;
        private @Nullable ResourceKey<AbilityDamageProfile> damageProfile;
        private @Nullable ProgramProfile program;

        public Builder translationKey(String value) {
            translationKey = Objects.requireNonNull(value);
            return this;
        }

        public Builder icon(ResourceLocation value) {
            icon = Objects.requireNonNull(value);
            return this;
        }

        public Builder development(float weight, AbilityFactorProfile profile) {
            if (!Float.isFinite(weight) || weight <= 0)
                throw new IllegalArgumentException("Invalid development weight");
            probability = weight;
            development = Objects.requireNonNull(profile);
            return this;
        }

        public Builder developmentProfile(AbilityFactorProfile profile) {
            return development(1.0f, profile);
        }

        public Builder resource(AbilityResourceSpec value) {
            resource = Objects.requireNonNull(value);
            return this;
        }

        public Builder commonSkills(boolean value) {
            commonSkills = value;
            return this;
        }

        public Builder defaultDamageType(ResourceKey<DamageType> value) {
            if (damageProfile != null)
                throw new IllegalStateException("Damage type and profile are mutually exclusive");
            damageType = Objects.requireNonNull(value);
            return this;
        }

        public Builder defaultDamageProfile(ResourceKey<AbilityDamageProfile> value) {
            if (damageType != null) throw new IllegalStateException("Damage type and profile are mutually exclusive");
            damageProfile = Objects.requireNonNull(value);
            return this;
        }

        public Builder program(ProgramProfile value) {
            program = Objects.requireNonNull(value);
            return this;
        }

        public AbilityCategory build() {
            if (translationKey == null || translationKey.isBlank() || icon == null) {
                throw new IllegalStateException("Category translation key and icon are required");
            }
            return new DeclaredCategory(this);
        }
    }

    private static final class DeclaredCategory extends AbilityCategory {
        private final String name;
        private final ResourceLocation icon;
        private final boolean commonSkills;
        private final @Nullable AbilityResourceSpec resource;
        private final @Nullable ResourceKey<DamageType> damageType;
        private final @Nullable ResourceKey<AbilityDamageProfile> damageProfile;
        private final @Nullable ProgramProfile program;

        private DeclaredCategory(Builder builder) {
            super(builder.probability, builder.development);
            name = Objects.requireNonNull(builder.translationKey);
            icon = Objects.requireNonNull(builder.icon);
            commonSkills = builder.commonSkills;
            resource = builder.resource;
            damageType = builder.damageType;
            damageProfile = builder.damageProfile;
            program = builder.program;
        }

        @Override
        public String getDisplayName() {
            return L10nUtil.get(name);
        }

        @Override
        public String getDescriptionId() {
            return name;
        }

        @Override
        public ResourceLocation getIcon() {
            return icon;
        }

        @Override
        public boolean supportsCommonSkills() {
            return commonSkills;
        }

        @Override
        public Optional<AbilityResourceSpec> getResourceSpec() {
            return Optional.ofNullable(resource);
        }

        @Override
        public Optional<ResourceKey<DamageType>> getDefaultDamageType() {
            return Optional.ofNullable(damageType);
        }

        @Override
        public Optional<ResourceKey<AbilityDamageProfile>> getDefaultDamageProfile() {
            return Optional.ofNullable(damageProfile);
        }

        @Override
        public Optional<ProgramProfile> getProgramProfile() {
            return Optional.ofNullable(program);
        }
    }

    public void initClient() {
    }

    /**
     * 要注意服务器不一定只初始化一次喵, 例如单人重新进入世界
     */
    public void initServer(MinecraftServerContext context) {
    }
}
