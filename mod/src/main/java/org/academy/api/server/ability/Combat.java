package org.academy.api.server.ability;

import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.damage.SkillDamageSource;
import org.jspecify.annotations.Nullable;

import java.util.function.DoublePredicate;
import java.util.function.Supplier;

public interface Combat {
    void syncTrueResistanceModifier(Player player, Identifier id, double amount, boolean enabled);

    int electricalInterruptionTicks(LivingEntity target);

    void banHeal(LivingEntity entity, double ceiling);

    void allowHeal(LivingEntity entity);

    void capTrueHealthTemporarily(LivingEntity entity, double value, long durationTicks);

    boolean canApplyMotionFrom(Entity source, Entity target);

    boolean blocksTeleport(Entity source, Entity target);

    boolean isHostileTarget(LivingEntity actor, LivingEntity target);

    void runInternalCorrection(Entity entity, Runnable action);

    void runWithMotionSource(Entity source, Runnable action);

    boolean isImmunePlayer(@Nullable Player player);

    boolean canDestroyBlocks(ServerPlayer player);

    boolean canDestroyBlocks(ServerPlayer player, Skill skill);

    boolean isFriendlyFireEnabled(Player player);

    boolean preventsFriendlyFire(Player attacker, LivingEntity target);

    void trySetPvpEnabled(ServerPlayer player, boolean enabled);

    boolean allowsPvp(@org.jspecify.annotations.Nullable Player attacker, LivingEntity target);

    boolean preventsPvp(Player attacker, LivingEntity target);

    boolean preventsPvp(Player attacker, Entity target);

    boolean apply(ServerPlayer attacker, LivingEntity target, Skill skill, ResourceKey<DamageType> type, float amount);

    boolean apply(ServerPlayer attacker, LivingEntity target, Skill skill, ResourceKey<DamageType> type, float amount, float maximumHealthPart);

    boolean applyDirect(ServerLevel level, LivingEntity target, SkillDamageSource source, float amount);

    boolean applyDirect(ServerLevel level, LivingEntity target, DamageSource source, float amount);

    boolean applyVerifiedTrueHealth(LivingEntity target, DamageSource source, float amount);

    boolean isHurtProbe(LivingEntity target, DamageSource source);

    boolean deniesBlockDestruction(Level effectLevel);

    boolean markHostile(LivingEntity attacker, LivingEntity target);

    boolean isHostile(LivingEntity attacker, LivingEntity target);

    record ProtectedResult<T>(T value, boolean preventedDeath) {}

    <T> ProtectedResult<T> protectDeath(LivingEntity subject, float remainingHealth, Supplier<T> action);

    void setLossGuard(LivingEntity subject, Identifier source, AbilityResourceAccount account, double costPerHealth, boolean enabled);

    float previewHealth(LivingEntity subject, float current, float requested);

    boolean commitHealth(LivingEntity subject, float current, float requested, DoublePredicate writer);

    float restoreHealth(LivingEntity entity, float amount);

    boolean areAllied(Entity first, Entity second);

    boolean bypassesMentalProtection(ServerPlayer actor, Identifier source);

    ResourceKey<DamageType> darkmatterDamage();

    ResourceKey<DamageType> mentalDamage();

    ResourceKey<DamageType> ctaDamage();
}
