package org.academy.internal.common.ability.darkmatter.modifier;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.enchanting.EnchantedEntityLootEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.darkmatter.DarkmatterModifiers;
import org.academy.api.common.ability.darkmatter.DarkmatterShape;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.internal.common.ability.darkmatter.equipment.DarkmatterEnchantments;
import org.academy.internal.common.ability.darkmatter.skills.lv1.DarkmatterShaping;
import org.academy.internal.common.ability.darkmatter.targeting.DarkmatterTargeting;
import org.academy.internal.common.world.item.DarkmatterItemUtil;

/** Mob attacks never fire the player attack event. Modify their original hit, not a second hurt call. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class DarkmatterMobWeapons {
    private DarkmatterMobWeapons() {}

    private static ItemStack weapon(DamageSource source, LivingEntity attacker) {
        if (attacker instanceof Player || source instanceof SkillDamageSource
                || !(attacker.level() instanceof ServerLevel)) return ItemStack.EMPTY;
        var direct = source.getDirectEntity();
        if (direct instanceof AbstractArrow arrow && arrow.getOwner() == attacker) {
            // An arrow carries the weapon/ammo snapshots from launch, even after a hand swap.
            return DarkmatterModifierRuntime.projectileSource(arrow);
        }
        if (direct != attacker || !(source.is(DamageTypes.MOB_ATTACK)
                || source.is(DamageTypes.MOB_ATTACK_NO_AGGRO) || source.is(DamageTypes.SPEAR)
                || source.is(DamageTypes.MACE_SMASH))) return ItemStack.EMPTY;
        var held = attacker.getWeaponItem();
        if (held.isEmpty() || !DarkmatterItemUtil.isOperational(held)) return ItemStack.EMPTY;
        return DarkmatterItemUtil.hasShapingEffects(held)
                || DarkmatterItemUtil.hasEnchantment(held, DarkmatterEnchantments.DARKMATTER)
                ? held : ItemStack.EMPTY;
    }

    public static void applyIncomingDamage(LivingIncomingDamageEvent event) {
        var source = event.getSource();
        if (!(source.getEntity() instanceof LivingEntity attacker)) return;
        var weapon = weapon(source, attacker);
        var target = event.getEntity();
        if (weapon.isEmpty() || !DarkmatterTargeting.isAttackableBy(attacker, target)) return;
        if (!DarkmatterItemUtil.hasShapingEffects(weapon)) {
            // A bare anvil enchantment has no stored phase. Never read the owner's abilities.
            event.setAmount(event.getAmount() + DarkmatterShaping.Server.enchantmentDamage(0));
            return;
        }
        var shape = DarkmatterItemUtil.shape(weapon);
        var nativeMelee = source.getDirectEntity() == attacker && DarkmatterItemUtil.hasNativeItemEffects(weapon);
        event.setAmount(shapedDamage(event.getAmount(), shape, nativeMelee,
                DarkmatterItemUtil.effectAlphaPower(weapon)) + DarkmatterModifierRuntime.creatureBonus(target, weapon));
        var penetration = DarkmatterShaping.Server.penetration(shape, DarkmatterItemUtil.effectBetaPower(weapon));
        if (penetration > 0) {
            event.addReductionModifier(DamageContainer.Reduction.ARMOR,
                    (hit, reduction) -> reduction * (1.0f - penetration));
        }
    }

    static float shapedDamage(float base, DarkmatterShape shape, boolean nativeMelee, float alpha) {
        // Non-mace native melee replaces the ordinary attack, as in the player attack handler.
        return nativeMelee && shape != DarkmatterShape.MACE
                ? DarkmatterShaping.Server.directDamage(shape, alpha)
                : base + DarkmatterShaping.Server.phaseDamageBonus(alpha);
    }

    @SubscribeEvent
    public static void onDamageApplied(LivingDamageEvent.Post event) {
        var source = event.getSource();
        if (!(event.getInflictedDamage() > 0) || !(source.getEntity() instanceof LivingEntity attacker)) return;
        var weapon = weapon(source, attacker);
        var target = event.getEntity();
        if (!DarkmatterItemUtil.hasShapingEffects(weapon)
                || !DarkmatterTargeting.allowsMobWeaponHit(attacker, target)) return;
        if (!target.isAlive()) {
            // NeoForge posts after die() and lastDamageSource assignment. Only this fatal hit qualifies.
            if (event.getHealthDamage() > 0 && target.deathTime == 0 && target.getLastDamageSource() == source) {
                DarkmatterModifierRuntime.applyImpactEffects(attacker, target, weapon);
            }
            return;
        }
        DarkmatterModifierRuntime.applyTargetEffects(attacker, target, weapon,
                source.getDirectEntity() instanceof AbstractArrow);
    }

    @SubscribeEvent
    public static void onLoot(EnchantedEntityLootEvent event) {
        var source = event.getDamageSource();
        if (!event.getEnchantment().is(Enchantments.LOOTING) || source == null
                || !(source.getEntity() instanceof LivingEntity attacker)) return;
        var weapon = weapon(source, attacker);
        if (weapon.isEmpty() || !DarkmatterTargeting.allowsMobWeaponHit(attacker, event.getEntity())) return;
        var lucky = DarkmatterItemUtil.modifierLevel(weapon, DarkmatterModifiers.LUCKY);
        if (lucky <= 0) return;
        // A previous player holder may already have synchronized native looting onto the item.
        var current = event.getEnchantmentLevel();
        event.setEnchantmentLevel(DarkmatterItemUtil.hasNativeItemEffects(weapon)
                ? Math.max(current, lucky) : current + lucky);
    }

    static void explode(LivingEntity attacker, Vec3 position, float radius) {
        var calculator = new ExplosionDamageCalculator() {
            private boolean allowed(Entity entity) {
                return entity instanceof LivingEntity living && DarkmatterTargeting.isAttackableBy(attacker, living);
            }

            @Override
            public boolean shouldDamageEntity(Explosion explosion, Entity entity) {
                return allowed(entity);
            }

            @Override
            public float getKnockbackMultiplier(Entity entity) {
                return allowed(entity) ? 1.0f : 0.0f;
            }
        };
        attacker.level().explode(attacker, null, calculator, position, radius, false, Level.ExplosionInteraction.NONE);
    }
}
