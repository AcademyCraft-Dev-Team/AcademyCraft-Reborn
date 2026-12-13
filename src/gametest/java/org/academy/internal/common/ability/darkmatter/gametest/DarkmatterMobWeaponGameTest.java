package org.academy.internal.common.ability.darkmatter.gametest;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityReference;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.neoforged.fml.ModList;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.darkmatter.DarkmatterModifiers;
import org.academy.api.common.ability.darkmatter.DarkmatterShapingProfile;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.darkmatter.targeting.DarkmatterTargeting;
import org.academy.internal.common.world.damagesource.FriendlyFireSetting;
import org.academy.internal.common.world.item.DarkmatterItemUtil;
import org.academy.internal.common.world.item.crafting.DarkmatterCoatingRecipe;

import java.util.List;
import java.util.Map;

import static org.academy.internal.common.world.item.Items.DARKMATTER_ARROW;
import static org.academy.internal.common.world.item.Items.DARKMATTER_COATING;
import static org.academy.internal.common.world.item.Items.DARKMATTER_SWORD;
import static org.academy.internal.common.world.entity.EntityTypes.MISAKA_SISTER;

final class DarkmatterMobWeaponGameTest {
    private DarkmatterMobWeaponGameTest() {}

    static void verify(GameTestHelper helper, ServerPlayer owner) {
        verifyAttacker(helper, owner, helper.spawn(EntityTypes.WOLF, 1, 2, 2));
        if (ModList.get().isLoaded("touhou_little_maid")) {
            var id = Identifier.parse("touhou_little_maid:maid");
            var type = BuiltInRegistries.ENTITY_TYPE.getOptional(id).orElseThrow();
            verifyAttacker(helper, owner, (TamableAnimal) helper.spawn(type, 1, 2, 2));
            AcademyCraft.LOGGER.info("Verified dark-matter equipment on {}", id);
        }
    }

    private static void verifyAttacker(GameTestHelper helper, ServerPlayer owner, TamableAnimal attacker) {
        var target = helper.spawn(EntityTypes.COW, 3, 2, 2);
        try {
            attacker.setNoAi(true);
            // Before ownership is assigned the player is a valid target for both weapon types.
            var nativeSword = new ItemStack(DARKMATTER_SWORD.get());
            DarkmatterItemUtil.setShapingProfile(nativeSword, DarkmatterShapingProfile.balanced(5, Map.of()));
            verifyConversion(helper, attacker, owner, nativeSword, 6);
            verifyConversion(helper, attacker, owner, coated(Items.IRON_SWORD, DarkmatterModifiers.MAGNETIC), 7.5f);
            attacker.setOwner(owner);
            target.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
            target.setHealth(100);
            helper.assertTrue(!DarkmatterTargeting.isAttackableBy(attacker, owner), "Owner was a valid target");
            verifyMelee(helper, attacker, target);
            verifyRanged(helper, attacker, target);
            verifyAllies(helper, owner, attacker, target);
        } finally {
            target.discard();
            attacker.discard();
        }
    }

    private static void verifyConversion(GameTestHelper helper, TamableAnimal attacker, ServerPlayer defender,
                                         ItemStack weapon, float expectedHalf) {
        var manager = AbilitySystemServer.getSystem(defender).getDarkmatterResourceManager();
        helper.assertTrue(manager.debugSetPools(defender, 10, 0, 0, 0), "Could not initialize defender matter");
        defender.setHealth(20);
        defender.invulnerableTime = 0;
        attacker.setItemInHand(InteractionHand.MAIN_HAND, weapon);
        var level = helper.getLevel();
        helper.assertTrue(defender.hurtServer(level, level.damageSources().mobAttack(attacker), 10),
                "Mob weapon damage rejected for defender");
        close(helper, 20 - expectedHalf, defender.getHealth(), "Weapon damage ignored matter absorption");
        close(helper, 10 - expectedHalf, manager.getView(defender).totalMatter(), "Wrong weapon damage converted");
    }

    private static void verifyMelee(GameTestHelper helper, TamableAnimal attacker, LivingEntity target) {
        var sword = new ItemStack(Items.IRON_SWORD);
        var base = melee(helper, attacker, target, sword);
        var enchanted = DarkmatterItemUtil.createAnvilUpgradeResult(attacker.registryAccess(), sword, null);
        close(helper, base + 6, melee(helper, attacker, target, enchanted), "Bare enchantment");

        var coated = coated(Items.IRON_SWORD, DarkmatterModifiers.FREEZING);
        close(helper, base + 5, melee(helper, attacker, target, coated), "Coating applied more or less than once");
        helper.assertTrue(target.hasEffect(MobEffects.SLOWNESS), "Melee coating omitted freezing");
        target.removeEffect(MobEffects.SLOWNESS);

        var nativeSword = new ItemStack(DARKMATTER_SWORD.get());
        DarkmatterItemUtil.setShapingProfile(nativeSword,
                DarkmatterShapingProfile.balanced(5, Map.of(DarkmatterModifiers.FREEZING, 1)));
        close(helper, 12, melee(helper, attacker, target, nativeSword), "Native sword stacked vanilla damage");
        helper.assertTrue(target.hasEffect(MobEffects.SLOWNESS), "Native sword omitted freezing");
        target.removeEffect(MobEffects.SLOWNESS);
        DarkmatterItemUtil.setIntegrity(nativeSword, 0);
        melee(helper, attacker, target, nativeSword);
        helper.assertTrue(!target.hasEffect(MobEffects.SLOWNESS), "Broken sword applied effects");
    }

    private static float melee(GameTestHelper helper, TamableAnimal attacker, LivingEntity target, ItemStack item) {
        attacker.setItemInHand(InteractionHand.MAIN_HAND, item);
        target.invulnerableTime = 0;
        var before = target.getHealth();
        helper.assertTrue(attacker.doHurtTarget(helper.getLevel(), target), "Mob attack was rejected");
        return before - target.getHealth();
    }

    private static void verifyRanged(GameTestHelper helper, TamableAnimal attacker, LivingEntity target) {
        var bow = coated(Items.BOW, DarkmatterModifiers.FREEZING);
        var ammo = new ItemStack(DARKMATTER_ARROW.get());
        DarkmatterItemUtil.setShapingProfile(ammo, DarkmatterShapingProfile.balanced(
                2, Map.of(DarkmatterModifiers.BURNING, 1)));
        close(helper, 8, shoot(helper, attacker, target, bow, ammo), "Bow should take precedence over arrow");
        helper.assertTrue(target.hasEffect(MobEffects.SLOWNESS) && !target.isOnFire(),
                "Arrow replaced the launching bow profile");
        target.removeEffect(MobEffects.SLOWNESS);
        close(helper, 5, shoot(helper, attacker, target, new ItemStack(Items.BOW), ammo), "Arrow fallback");
        helper.assertTrue(target.isOnFire(), "Native arrow omitted burning");
        target.clearFire();
        var enchanted = DarkmatterItemUtil.createAnvilUpgradeResult(
                attacker.registryAccess(), new ItemStack(Items.BOW), null);
        close(helper, 3, shoot(helper, attacker, target, enchanted, new ItemStack(Items.ARROW)),
                "A pure melee enchantment leaked onto an arrow");
    }

    private static float shoot(GameTestHelper helper, TamableAnimal attacker, LivingEntity target,
                               ItemStack bow, ItemStack ammo) {
        attacker.setItemInHand(InteractionHand.MAIN_HAND, bow);
        var arrow = ProjectileUtil.getMobArrow(attacker, ammo, 1.0f, bow);
        try {
            arrow.setBaseDamage(2);
            arrow.setPos(target.position().add(-1.1, 0.7, 0));
            arrow.setDeltaMovement(1.5, 0, 0);
            helper.assertTrue(helper.getLevel().addFreshEntity(arrow), "Could not spawn test arrow");
            attacker.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            target.invulnerableTime = 0;
            var before = target.getHealth();
            arrow.tick();
            return before - target.getHealth();
        } finally {
            arrow.discard();
        }
    }

    private static void verifyAllies(GameTestHelper helper, ServerPlayer owner,
                                     TamableAnimal attacker, LivingEntity target) {
        var scoreboard = helper.getLevel().getScoreboard();
        var team = scoreboard.addPlayerTeam("dm_mob_test");
        var ally = helper.spawn(EntityTypes.COW, 3, 2, 3);
        var other = helper.spawn(EntityTypes.COW, 3, 2, 1);
        var sister = helper.spawn(MISAKA_SISTER.get(), 4, 2, 3);
        var friendlyFire = FriendlyFireSetting.isFriendlyFireEnabled(owner);
        try {
            FriendlyFireSetting.setFriendlyFireEnabled(owner, false);
            helper.assertTrue(!DarkmatterTargeting.isAttackableBy(attacker, sister),
                    "Mob ignored the owner's friendly-fire setting");
            var sisterHealth = sister.getHealth();
            scoreboard.addPlayerToTeam(owner.getScoreboardName(), team);
            scoreboard.addPlayerToTeam(ally.getScoreboardName(), team);
            helper.assertTrue(!DarkmatterTargeting.isAttackableBy(attacker, ally),
                    "Owner's team was not recognized for " + attacker.getType());
            var echo = coated(Items.IRON_SWORD, DarkmatterModifiers.ECHO);
            melee(helper, attacker, target, echo);
            close(helper, ally.getMaxHealth(), ally.getHealth(), "Echo hit the owner's ally");
            close(helper, 1.375f, other.getMaxHealth() - other.getHealth(), "Echo was lost or recursive");
            scoreboard.addPlayerToTeam(target.getScoreboardName(), team);
            var base = melee(helper, attacker, target, new ItemStack(Items.IRON_SWORD));
            close(helper, base, melee(helper, attacker, target, coated(Items.IRON_SWORD, DarkmatterModifiers.FREEZING)),
                    "Coating added damage to an allied target");
            helper.assertTrue(!target.hasEffect(MobEffects.SLOWNESS), "Coating froze an allied target");
            scoreboard.removePlayerFromTeam(target.getScoreboardName(), team);
            target.setHealth(1);
            other.setHealth(other.getMaxHealth());
            melee(helper, attacker, target, echo);
            helper.assertTrue(!target.isAlive(), "Expected a lethal echo strike");
            close(helper, 1.375f, other.getMaxHealth() - other.getHealth(), "Lethal echo was lost or recursive");
            close(helper, ally.getMaxHealth(), ally.getHealth(), "Lethal echo hit an ally");
            close(helper, sisterHealth, sister.getHealth(), "Echo hit a protected sister");
            var sameOwner = helper.spawn(EntityTypes.WOLF, 2, 2, 3);
            try {
                attacker.setOwnerReference(EntityReference.of(owner.getUUID()));
                sameOwner.setOwnerReference(EntityReference.of(owner.getUUID()));
                helper.assertTrue(!DarkmatterTargeting.isAttackableBy(attacker, sameOwner),
                        "Unloaded owner did not protect a second pet");
            } finally {
                sameOwner.discard();
            }
        } finally {
            FriendlyFireSetting.setFriendlyFireEnabled(owner, friendlyFire);
            scoreboard.removePlayerTeam(team);
            ally.discard();
            other.discard();
            sister.discard();
        }
    }

    private static ItemStack coated(Item item, String modifier) {
        var coating = new ItemStack(DARKMATTER_COATING.get());
        DarkmatterItemUtil.setShapingProfile(coating, DarkmatterShapingProfile.balanced(5, Map.of(modifier, 1)));
        return new DarkmatterCoatingRecipe().assemble(CraftingInput.of(2, 1, List.of(coating, new ItemStack(item))));
    }

    private static void close(GameTestHelper helper, float expected, float actual, String label) {
        helper.assertTrue(Math.abs(expected - actual) < 0.001f, label + ": expected " + expected + ", got " + actual);
    }
}
