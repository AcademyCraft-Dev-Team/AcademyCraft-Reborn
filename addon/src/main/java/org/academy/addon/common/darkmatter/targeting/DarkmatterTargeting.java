package org.academy.addon.common.darkmatter.targeting;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import org.academy.addon.common.darkmatter.Darkmatter;
import org.academy.addon.common.world.entity.ability.DarkmatterBeetle;
import org.academy.addon.registry.AddonSkills;
import org.academy.api.common.damage.SkillDamageSource;
import org.jspecify.annotations.Nullable;

import java.util.HashSet;
import java.util.UUID;

import static org.academy.AcademyServices.COMBAT;

public final class DarkmatterTargeting {
    private static final ThreadLocal<@Nullable PvpBypass> PVP_BYPASS = new ThreadLocal<>();

    private DarkmatterTargeting() {
    }

    public static boolean isNetworkMember(Entity entity) {
        return entity instanceof DarkmatterBeetle;
    }

    public static boolean areAllied(@Nullable Entity first, @Nullable Entity second) {
        if (first == null || second == null) return false;
        if (first == second
                || COMBAT.areAllied(first, second)
                || COMBAT.areAllied(second, first)) return true;
        if (first instanceof DarkmatterBeetle beetle && beetle.isOwnerAlly(second)) return true;
        return second instanceof DarkmatterBeetle beetle && beetle.isOwnerAlly(first);
    }

    public static boolean isAttackableBy(@Nullable ServerPlayer owner, @Nullable LivingEntity target) {
        if (owner == null || target == null || target == owner || !target.isAlive()
                || target.isRemoved() || isNetworkMember(target)) return false;
        if (target instanceof Player player && (player.isCreative() || player.isSpectator())) {
            return false;
        }
        if (COMBAT.preventsPvp(owner, target)) return false;
        if (areAllied(owner, target)) return false;
        return !(target instanceof TamableAnimal tame && tame.isOwnedBy(owner));
    }

    public static boolean isAttackableBy(LivingEntity attacker, @Nullable LivingEntity target) {
        if (attacker instanceof ServerPlayer player) return isAttackableBy(player, target);
        return target != null && target.isAlive() && allowsMobWeaponHit(attacker, target);
    }

    public static boolean allowsMobWeaponHit(@Nullable LivingEntity attacker, @Nullable LivingEntity target) {
        if (attacker == null || attacker instanceof Player || target == null || attacker.level() != target.level()
                || target.isRemoved() || isNetworkMember(target)
                || areAllied(attacker, target)) return false;
        if (target instanceof Player player && (player.isCreative() || player.isSpectator())) return false;
        var ownerRef = attacker instanceof OwnableEntity owned ? owned.getOwnerUUID() : null;
        var targetRef = target instanceof OwnableEntity owned ? owned.getOwnerUUID() : null;
        if (ownerRef != null && (ownerRef.equals(target.getUUID()) || ownerRef.equals(targetRef))) return false;
        var owner = friendlyFireOwner(attacker);
        var targetOwner = friendlyFireOwner(target);
        if (areAllied(owner, target) || areAllied(attacker, targetOwner)
                || areAllied(owner, targetOwner)) return false;
        if (owner instanceof ServerPlayer player) {
            return target instanceof Player
                    ? COMBAT.allowsPvp(player, target)
                    : !COMBAT.preventsFriendlyFire(player, target);
        }
        return !(target instanceof Player) || ownerRef == null;
    }

    private static @Nullable LivingEntity friendlyFireOwner(LivingEntity entity) {
        if (!(entity instanceof OwnableEntity owned)) return null;
        var owner = owned.getOwner();
        if (!(owner instanceof OwnableEntity)) return owner;
        var seen = new HashSet<LivingEntity>();
        seen.add(entity);
        while (owner instanceof OwnableEntity parent) {
            if (!seen.add(owner)) return owned.getOwner();
            owner = parent.getOwner();
        }
        return owner != null ? owner : owned.getOwner();
    }

    public static boolean isEnemyTarget(ServerPlayer owner, LivingEntity target) {
        if (!isAttackableBy(owner, target)) return false;
        if (target instanceof Player) return true;
        return COMBAT.isHostile(owner, target)
                || target instanceof Enemy
                || target instanceof Mob mob && mob.getTarget() == owner;
    }

    public static boolean isDarkmatterDamage(DamageSource source) {
        return source instanceof SkillDamageSource skillSource
                && skillSource.getSkill().getCategory() instanceof Darkmatter;
    }

    public static boolean hurt(
            ServerLevel level,
            LivingEntity target,
            DamageSource source,
            float amount
    ) {
        if (!isDarkmatterDamage(source)) return target.hurt(source, amount);
        if (isNetworkMember(target)) return false;
        if (source instanceof SkillDamageSource equipment && equipment.getSkill() == AddonSkills.DARKMATTER_SHAPING.get()
                && source.getEntity() instanceof LivingEntity attacker && !(attacker instanceof Player)) {
            return isAttackableBy(attacker, target) && target.hurt(source, amount);
        }
        if (!(source instanceof SkillDamageSource skillSource)
                || !(source.getEntity() instanceof ServerPlayer owner)
                || !isAttackableBy(owner, target)) return false;
        if (target instanceof ServerPlayer player && !player.canHarmPlayer(owner)) {
            var previous = PVP_BYPASS.get();
            PVP_BYPASS.set(new PvpBypass(player.getUUID(), owner.getUUID()));
            try {
                return target.hurt(skillSource, amount);
            } finally {
                if (previous == null) PVP_BYPASS.remove();
                else PVP_BYPASS.set(previous);
            }
        }
        return target.hurt(source, amount);
    }

    public static boolean shouldBypassPvpCheck(@Nullable ServerPlayer victim, @Nullable Player attacker) {
        var bypass = PVP_BYPASS.get();
        return bypass != null && victim != null && attacker != null
                && bypass.victim().equals(victim.getUUID())
                && bypass.attacker().equals(attacker.getUUID());
    }

    private record PvpBypass(UUID victim, UUID attacker) {
    }
}
