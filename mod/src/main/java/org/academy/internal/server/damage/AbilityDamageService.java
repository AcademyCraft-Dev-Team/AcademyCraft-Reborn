package org.academy.internal.server.damage;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.damage.AbilityDamageProfile;
import org.academy.api.common.damage.DamageComposition;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.common.damage.SkillDamageTypeResolver;
import org.academy.internal.common.world.damagesource.AbilityDamageProfiles;
import org.academy.internal.common.world.damagesource.CTAEntityActuallyHurt;
import org.academy.internal.common.world.damagesource.SkillDamageUtil;
import org.academy.internal.server.team.TeamRelations;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

/**
 * Damage settlement for an already authorized skill cast. The caller owns cast/maintenance costs;
 * this method does not charge again for each target or damage pulse. No fallback hit is retried.
 */
public final class AbilityDamageService {
    private AbilityDamageService() {
    }

    public record Request(float amount, float maximumHealthPart,
                          @Nullable ResourceKey<DamageType> damageType,
                          @Nullable ResourceKey<AbilityDamageProfile> damageProfile) {
        public Request {
            if (!Float.isFinite(amount) || amount <= 0 || !Float.isFinite(maximumHealthPart)
                    || maximumHealthPart < 0 || maximumHealthPart > amount) {
                throw new IllegalArgumentException("Invalid damage composition");
            }
            if (damageType != null && damageProfile != null)
                throw new IllegalArgumentException("Choose type or profile");
        }

        public static Request of(float amount) {
            return new Request(amount, 0, null, null);
        }

        public Request withType(ResourceKey<DamageType> type) {
            return new Request(amount, maximumHealthPart, Objects.requireNonNull(type), null);
        }

        public Request withProfile(ResourceKey<AbilityDamageProfile> profile) {
            return new Request(amount, maximumHealthPart, null, Objects.requireNonNull(profile));
        }
    }

    public record Result(boolean applied, float healthLost, float absorptionLost) {
    }

    private static float health(LivingEntity target, boolean trueHealth) {
        return trueHealth ? CTAEntityActuallyHurt.readTrueHealth(target) : target.getHealth();
    }

    /**
     * Settles a hit whose source is already configured, preserving direct-entity attribution,
     * electrical charge points and other source metadata. Cast costs are owned by the caller.
     */
    public static Result applySource(ServerLevel level, LivingEntity target, SkillDamageSource source,
                                     float amount, float maximumHealthPart) {
        Objects.requireNonNull(level);
        Objects.requireNonNull(target);
        Objects.requireNonNull(source);
        if (!level.getServer().isSameThread())
            throw new IllegalStateException("Ability damage requires the server thread");
        if (target.level() != level || !target.isAlive()) return new Result(false, 0, 0);
        var trueHealth = org.academy.internal.common.world.damagesource.DamageTypes.usesVerifiedTrueHealth(source);
        var health = health(target, trueHealth);
        var absorption = target.getAbsorptionAmount();
        var applied = trueHealth
                ? DamageComposition.withMaximumHealthPart(target, source, maximumHealthPart,
                        () -> SkillDamageUtil.applyVerifiedTrueHealth(target, source, amount))
                : DamageComposition.hurt(target, level, source, amount, maximumHealthPart);
        return new Result(applied, Math.max(0, health - health(target, trueHealth)),
                Math.max(0, absorption - target.getAbsorptionAmount()));
    }

    public static Result apply(LivingEntity controller, LivingEntity target, Skill skill, Request request) {
        if (controller instanceof ServerPlayer player) return apply(player, target, skill, request);
        if (!(controller.level() instanceof ServerLevel level)
                || target.level() != level || controller == target
                || TeamRelations.areAllied(controller, target)) return new Result(false, 0, 0);
        if (!level.getServer().isSameThread()) throw new IllegalStateException("Ability damage requires the server thread");
        var type = request.damageType() != null ? request.damageType()
                : request.damageProfile() != null ? AbilityDamageProfiles.require(request.damageProfile()).damageType()
                : SkillDamageTypeResolver.resolve(skill);
        if (type == null) type = DamageTypes.MOB_ATTACK;
        var source = SkillDamageSource.of(controller, skill, type);
        return applySource(level, target, source, request.amount(), request.maximumHealthPart());
    }

    public static Result apply(ServerPlayer controller, LivingEntity target, Skill skill, Request request) {
        Objects.requireNonNull(controller);
        Objects.requireNonNull(target);
        Objects.requireNonNull(skill);
        Objects.requireNonNull(request);
        if (!controller.serverLevel().getServer().isSameThread()) {
            throw new IllegalStateException("Ability damage requires the server thread");
        }
        if (controller.level() != target.level()) return new Result(false, 0, 0);
        var type = request.damageType() != null ? request.damageType()
                : request.damageProfile() != null ? AbilityDamageProfile.require(request.damageProfile()).damageType()
                : SkillDamageTypeResolver.resolve(skill);
        if (type == null) type = DamageTypes.PLAYER_ATTACK;
        controller.level().registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(type);
        var trueHealth = org.academy.internal.common.world.damagesource.DamageTypes.usesVerifiedTrueHealth(type);
        var health = health(target, trueHealth);
        var absorption = target.getAbsorptionAmount();
        var applied = SkillDamageUtil.apply(
                controller, target, skill, type, request.amount(), request.maximumHealthPart());
        return new Result(applied, Math.max(0, health - health(target, trueHealth)),
                Math.max(0, absorption - target.getAbsorptionAmount()));
    }
}
