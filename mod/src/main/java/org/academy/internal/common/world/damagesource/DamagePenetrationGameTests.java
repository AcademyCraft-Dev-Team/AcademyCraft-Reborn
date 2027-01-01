package org.academy.internal.common.world.damagesource;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.MapCodec;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInstance;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.tags.TagKey;
import net.minecraft.tags.TagLoader;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.attribute.PlayerAttributes;
import org.academy.api.common.damage.DamageComposition;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.common.entitycontrol.MentalControlTags;
import org.academy.api.common.gametest.GameTestData;
import org.academy.api.server.entity.SurvivalDefenseProfile;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.aeromanip.AeromanipSuffocationRuntime;
import org.academy.internal.common.ability.aeromanip.targeting.AeromanipTargeting;
import org.academy.internal.common.ability.program.ProgramDamageGameTests;
import org.academy.internal.common.attribute.PlayerAttributeRuntime;
import org.academy.internal.common.entitycontrol.EntityControlApi;
import org.academy.internal.common.entitycontrol.TrueHealthOffsetRuntime;
import org.academy.internal.server.entity.SurvivalDefense;

import java.util.*;

@EventBusSubscriber
public final class DamagePenetrationGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("damage_penetration_function");
    private static final EquipmentSlot[] ARMOR = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };

    private DamagePenetrationGameTests() {
    }

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent
    private static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(TYPE, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("damage_penetration"), new Instance(GameTestData.of(
                environment, Identifier.withDefaultNamespace("empty"), 100, 0, true,
                Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static ServerPlayer player(GameTestHelper helper, String name) {
        var level = helper.getLevel();
        var profile = new GameProfile(UUID.randomUUID(), name);
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.connection.markClientLoaded();
        player.setGameMode(GameType.SURVIVAL);
        return player;
    }

    public static void reset(LivingEntity target, boolean protection, float absorption) {
        AeromanipSuffocationRuntime.clear(target);
        TrueHealthOffsetRuntime.clear(target);
        EntityControlApi.clearTemporaryTrueHealthCap(target);
        target.removeAllEffects();
        target.stopUsingItem();
        target.damageCooldownTime = 0;
        Objects.requireNonNull(target.getAttribute(Attributes.MAX_HEALTH)).setBaseValue(1000);
        Objects.requireNonNull(target.getAttribute(Attributes.MAX_ABSORPTION)).setBaseValue(1000);
        Objects.requireNonNull(target.getAttribute(Attributes.ARMOR)).setBaseValue(30);
        Objects.requireNonNull(target.getAttribute(Attributes.ARMOR_TOUGHNESS)).setBaseValue(20);
        if (target instanceof ServerPlayer player) {
            Objects.requireNonNull(player.getAttribute(PlayerAttributes.TRUE_RESISTANCE)).setBaseValue(0);
        }
        PlayerAttributeRuntime.runWithoutResistance(() -> target.setHealth(1000));
        target.setAbsorptionAmount(absorption);
        var items = List.of(Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE,
                Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS);
        for (var index = 0; index < ARMOR.length; index++) {
            var stack = new ItemStack(items.get(index));
            if (protection) {
                stack.enchant(target.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                        .getOrThrow(Enchantments.PROTECTION), 4);
            }
            target.setItemSlot(ARMOR[index], stack);
        }
    }

    private static void closeTo(GameTestHelper helper, float actual, float expected, String description) {
        helper.assertTrue(Math.abs(actual - expected) < 0.02f,
                description + ": expected " + expected + ", got " + actual);
    }

    private static void verifyPenetration(GameTestHelper helper, ServerPlayer attacker, LivingEntity target) {
        verifyPenetration(helper, attacker, target, List.of(
                new Hit(DamageTypes.MELT_DAMAGE, Skills.SINGLE_HIGH_SPEED_ELECTRON_BEAM.get()),
                new Hit(DamageTypes.SPACE_DAMAGE, Skills.THREATENING_TELEPORT.get())));

        reset(target, true, 50);
        var electric = SkillDamageSource.of(attacker, Skills.ELECTRICAL_CONTACT.get());
        target.hurtServer(helper.getLevel(), electric, 20);
        closeTo(helper, target.getHealth(), 1000, "Electric control retains absorption");
        helper.assertTrue(target.getAbsorptionAmount() > 30 && target.getAbsorptionAmount() < 50,
                "Electric control must still be reduced by Protection and consume absorption");
    }

    public static void verifyPenetration(GameTestHelper helper, ServerPlayer attacker, LivingEntity target, List<Hit> hits) {
        for (var hit : hits) {
            var melt = hit.type == DamageTypes.MELT_DAMAGE;
            var label = target.getType() + " " + hit.type;
            reset(target, true, 50);
            var source = SkillDamageSource.of(attacker, hit.skill, hit.type);
            helper.assertTrue(target.hurtServer(helper.getLevel(), source, 20), label + " must hit");
            closeTo(helper, target.getHealth(), melt ? 1000 : 980, label + " armor/enchantment bypass");
            closeTo(helper, target.getAbsorptionAmount(), melt ? 30 : 50, label + " absorption policy");
            if (melt) {
                helper.assertTrue(!target.hasEffect(MobEffects.NAUSEA),
                        "Absorption-only melt damage must not apply radiation");
            }

            reset(target, true, 0);
            target.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 200, 0));
            helper.assertTrue(SkillDamageUtil.apply(attacker, target, hit.skill, hit.type, 20),
                    label + " public direct entry must hit");
            closeTo(helper, target.getHealth(), melt ? 980 : 984, label + " resistance potion policy");

            if (target instanceof ServerPlayer defender) {
                reset(target, true, 50);
                Objects.requireNonNull(defender.getAttribute(PlayerAttributes.TRUE_RESISTANCE)).setBaseValue(2);
                target.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 200, 0));
                if (melt) target.setAbsorptionAmount(0);
                helper.assertTrue(SkillDamageUtil.apply(attacker, target, hit.skill, hit.type, 20, 10),
                        label + " composed damage must hit");
                closeTo(helper, target.getHealth(), melt ? 980 : 987.2f,
                        label + " true resistance policy");
                closeTo(helper, target.getAbsorptionAmount(), melt ? 0 : 50,
                        label + " composed damage preserves absorption");
            }
        }

    }

    private static void verifyAirRoute(GameTestHelper helper, ServerPlayer attacker, LivingEntity target) {
        for (var hit : List.of(
                new Hit(DamageTypes.VACUUM_SUFFOCATION, Skills.VACUUM_DOMAIN.get()),
                new Hit(DamageTypes.ADIABATIC_COMPRESSION, Skills.ADIABATIC_COMPRESSION.get()))) {
            var label = target.getType() + " " + hit.type;
            reset(target, false, 0);
            target.damageCooldownTime = 20;
            target.lastHurt = 20;
            var source = SkillDamageSource.of(attacker, hit.skill, hit.type);
            for (var index = 0; index < 2; index++) {
                helper.assertTrue(DamageComposition.hurt(target, helper.getLevel(), source, 20, 20),
                        label + " must bypass hurt cooldown on consecutive hits");
                helper.assertTrue(target.damageCooldownTime == 0, label + " must clear the hurt cooldown");
            }
            var compression = hit.type == DamageTypes.ADIABATIC_COMPRESSION;
            closeTo(helper, AeromanipSuffocationRuntime.value(target), compression ? 360 : 0,
                    label + " consecutive suffocation buildup");
            closeTo(helper, target.getHealth(), 960, label + " retains armor bypass");
            var lastSource = target.getLastDamageSource();
            helper.assertTrue(lastSource != null && lastSource.is(hit.type), label + " retains type");
            for (var slot : ARMOR) {
                helper.assertTrue(target.getItemBySlot(slot).getDamageValue() == 0,
                        label + " percentage-only hit must not add heavy-cut equipment wear");
            }

            if (compression) {
                reset(target, false, 0);
                helper.assertTrue(DamageComposition.hurt(target, helper.getLevel(), source, 20, 4),
                        label + " mixed hit must apply");
                closeTo(helper, target.getHealth(), 1000 - 20 * 1.18f,
                        label + " suffocation amplifies the entire mixed hit");
            }

            reset(target, true, 50);
            target.hurtServer(helper.getLevel(), source, 20);
            closeTo(helper, target.getHealth(), 1000, label + " retains absorption");
            helper.assertTrue(target.getAbsorptionAmount() > 30 && target.getAbsorptionAmount() < 50,
                    label + " retains Protection enchantment");

            reset(target, false, 0);
            target.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 200, 0));
            if (target instanceof ServerPlayer defender) {
                Objects.requireNonNull(defender.getAttribute(PlayerAttributes.TRUE_RESISTANCE)).setBaseValue(2);
            }
            target.hurtServer(helper.getLevel(), source, 20);
            var firstHit = compression ? 23.6f : 20;
            var reduction = target instanceof ServerPlayer ? 0.64f : 0.8f;
            closeTo(helper, target.getHealth(), 1000 - firstHit * reduction,
                    label + " retains potion and true resistance");
        }
    }

    private static void verifyDischarge(GameTestHelper helper, ServerPlayer attacker) {
        var target = helper.spawn(EntityTypes.COW, 4, 2, 5);
        target.setNoAi(true);
        reset(target, false, 0);
        try {
            var arc = SkillDamageSource.of(attacker, Skills.ARC_GENERATE.get());
            for (var index = 0; index < 5; index++) {
                target.damageCooldownTime = 0;
                target.hurtServer(helper.getLevel(), arc, 1);
            }
            closeTo(helper, target.getHealth(), 985, "Five one-damage hits add one percent discharge damage");
            helper.assertTrue(AbilityCategories.ELECTROMASTER.get().electricalCharge(target) == 0,
                    "Discharge must not award itself another charge");
            helper.assertTrue(AbilityCategories.ELECTROMASTER.get().isParalyzed(target), "Discharge retains paralysis");
            helper.assertTrue(CategoryDamageRuntime.electricalInterruptionTicks(target)
                            == AbilityCategories.ELECTROMASTER.get().electricalInterruptionTicks(target),
                    "Damage and skill handlers must observe the same interruption");
            var dischargeSource = target.getLastDamageSource();
            helper.assertTrue(dischargeSource != null && dischargeSource.is(DamageTypes.ELECTRO_DAMAGE)
                            && dischargeSource.getEntity() == attacker,
                    "Discharge retains electrical type and attacker");

            helper.assertTrue(target.getLastDamageSource() instanceof SkillDamageSource skillSource
                            && skillSource.getSkill() == Skills.ARC_GENERATE.get()
                            && skillSource.electricalChargePoints() == 0
                            && DamageTypes.usesVerifiedTrueHealth(skillSource),
                    "Discharge must retain skill attribution, zero charge and VEC settlement");
            helper.assertTrue(AbilityCategories.ELECTROMASTER.get().electricalInterruptionTicks(target) > 0,
                    "Discharge must enter the same action gate as mental stupor");

            var heavy = arc.withElectricalChargePoints(3);
            for (var index = 0; index < 2; index++) {
                target.damageCooldownTime = 0;
                target.hurtServer(helper.getLevel(), heavy, 1);
            }
            closeTo(helper, target.getHealth(), 973, "Six more points trigger one percent discharge damage");
            helper.assertTrue(AbilityCategories.ELECTROMASTER.get().electricalCharge(target) == 1,
                    "Discharge preserves excess charge");
            AbilityCategories.ELECTROMASTER.get().addCharge(target, 9, arc);
            closeTo(helper, target.getHealth(), 953, "Each threshold in a batched charge adds one percent damage");
            helper.assertTrue(AbilityCategories.ELECTROMASTER.get().electricalCharge(target) == 0,
                    "Batched discharge cannot recurse");

            var discharge = arc.withElectricalChargePoints(0);
            var reflected = ReflectedSkillDamageSource.from(discharge, attacker, arc.getSkill(), target);
            helper.assertTrue(reflected.electricalChargePoints() == 0,
                    "Reflected discharge must preserve its zero-charge marker");
            var reflectedHeavy = ReflectedSkillDamageSource.from(heavy, attacker, arc.getSkill(), target);
            helper.assertTrue(reflectedHeavy.electricalChargePoints() == 3,
                    "Reflection must also retain explicit primary-hit charge points");

            reset(target, true, 50);
            AbilityCategories.ELECTROMASTER.get().addCharge(target, 5, arc);
            closeTo(helper, target.getHealth(), 990, "VEC-grade discharge bypasses absorption and Protection");
            closeTo(helper, target.getAbsorptionAmount(), 50.0f,
                    "VEC-grade discharge leaves absorption untouched");

            var config = helper.getLevel().getServer()
                    .getAcademyCraftServer().getAbilityConfig();
            var settings = config.electromaster;
            var previousMultiplier = config.damageMultiplier;
            var previousEnabled = settings.paralysisDamageEnabled;
            var previousMinimum = settings.paralysisMinimumDamage;
            var previousFraction = settings.paralysisMaxHealthFraction;
            try {
                settings.paralysisDamageEnabled = false;
                reset(target, false, 0);
                AbilityCategories.ELECTROMASTER.get().addCharge(target, 5, arc);
                closeTo(helper, target.getHealth(), 1000, "Disabled paralysis damage must not hurt");
                helper.assertTrue(AbilityCategories.ELECTROMASTER.get().electricalInterruptionTicks(target) > 0,
                        "Disabling damage must preserve action interruption");

                settings.paralysisDamageEnabled = true;
                settings.paralysisMinimumDamage = 3;
                settings.paralysisMaxHealthFraction = 0.02f;
                config.damageMultiplier = 3;
                AbilityCategories.ELECTROMASTER.get().addCharge(target, 5, arc);
                closeTo(helper, target.getHealth(), 980, "Server fraction must control damage independently of ordinary multipliers");

                reset(target, false, 0);
                config.damageMultiplier = previousMultiplier;
                Objects.requireNonNull(target.getAttribute(Attributes.MAX_HEALTH)).setBaseValue(100);
                target.setHealth(100);
                AbilityCategories.ELECTROMASTER.get().addCharge(target, 5, arc);
                closeTo(helper, target.getHealth(), 97, "Configured minimum must win on small targets");
            } finally {
                config.damageMultiplier = previousMultiplier;
                settings.paralysisDamageEnabled = previousEnabled;
                settings.paralysisMinimumDamage = previousMinimum;
                settings.paralysisMaxHealthFraction = previousFraction;
            }
            reset(target, false, 0);
            target.damageCooldownTime = 20;
            AbilityCategories.ELECTROMASTER.get().addCharge(target, 5);
            closeTo(helper, target.getHealth(), 990,
                    "Unattributed public charge API also uses VEC-grade settlement");
            var unattributed = target.getLastDamageSource();
            helper.assertTrue(unattributed != null && unattributed.is(DamageTypes.ELECTRO_DAMAGE),
                    "Unattributed discharge still uses electrodamage");

            reset(target, false, 0);
            target.setHealth(1);
            AbilityCategories.ELECTROMASTER.get().addCharge(target, 5, arc);
            var lethal = target.getLastDamageSource();
            helper.assertTrue(target.isDeadOrDying() && lethal != null && lethal.getEntity() == attacker,
                    "A lethal discharge retains normal death completion and kill attribution");
        } finally {
            target.discard();
        }
    }

    private static void verifyParalysisImmunity(GameTestHelper helper, ServerPlayer attacker) {
        var target = helper.spawn(EntityTypes.COW, 6, 2, 5);
        target.setNoAi(true);
        var source = SkillDamageSource.of(attacker, Skills.ARC_GENERATE.get());
        var settings = helper.getLevel().getServer()
                .getAcademyCraftServer().getAbilityConfig().electromaster;
        var previousEnabled = settings.paralysisDamageEnabled;
        var registry = BuiltInRegistries.ENTITY_TYPE;
        var originalTags = new HashMap<TagKey<EntityType<?>>,
                List<Holder<EntityType<?>>>>();
        registry.listTags().forEach(tag -> originalTags.put(tag.key(), tag.stream().toList()));
        try {
            target.setPermanentlyInvulnerable(true);
            for (var enabled : new boolean[]{true, false}) {
                settings.paralysisDamageEnabled = enabled;
                helper.assertTrue(AbilityCategories.ELECTROMASTER.get().addCharge(target, 5, source) == 0,
                        "Invulnerable targets must reject paralysis even when extra damage is disabled");
                helper.assertTrue(!AbilityCategories.ELECTROMASTER.get().isParalyzed(target)
                                && AbilityCategories.ELECTROMASTER.get().electricalInterruptionTicks(target) == 0,
                        "Rejected damage must not install either paralysis timer");
                closeTo(helper, target.getHealth(), 10, "Invulnerability must preserve health");
            }
            target.setPermanentlyInvulnerable(false);
            try (var _ = SurvivalDefense.acquire(target,
                    SurvivalDefenseProfile.absolute(target.getHealth()))) {
                for (var enabled : new boolean[]{true, false}) {
                    settings.paralysisDamageEnabled = enabled;
                    helper.assertTrue(AbilityCategories.ELECTROMASTER.get().addCharge(target, 5, source) == 0,
                            "Absolute damage protection must also block the interruption");
                    helper.assertTrue(!AbilityCategories.ELECTROMASTER.get().isParalyzed(target),
                            "Absolute protection must not receive paralysis");
                }
            }
            settings.paralysisDamageEnabled = true;
            var config = helper.getLevel().getServer()
                    .getAcademyCraftServer().getAbilityConfig();
            var previousMultiplier = config.damageMultiplier;
            try {
                config.damageMultiplier = 0.0f;
                helper.assertTrue(AbilityCategories.ELECTROMASTER.get().addCharge(target, 5, source) == 0,
                        "A zero-damage settlement must not trigger paralysis");
                helper.assertTrue(AbilityCategories.ELECTROMASTER.get().electricalInterruptionTicks(target) == 0,
                        "Rejected settlement must not install an action lock");
            } finally {
                config.damageMultiplier = previousMultiplier;
            }
            var testTags = new HashMap<>(originalTags);
            var immuneTypes = new ArrayList<>(originalTags.getOrDefault(
                    MentalControlTags.IMMUNE, List.of()));
            immuneTypes.add(BuiltInRegistries.ENTITY_TYPE.wrapAsHolder(EntityTypes.COW));
            testTags.put(MentalControlTags.IMMUNE, immuneTypes);
            registry.prepareTagReload(new TagLoader.LoadResult<>(registry.key(), testTags)).apply();
            helper.assertTrue(target.getType().builtInRegistryHolder().is(MentalControlTags.IMMUNE),
                    "Fixture must be immune to mental control");
            helper.assertTrue(AbilityCategories.ELECTROMASTER.get().addCharge(target, 5, source) == 1,
                    "Mental protection must not prevent electrical paralysis");
            closeTo(helper, target.getHealth(), 8, "Mental protection must not prevent electrical damage");
            helper.assertTrue(AbilityCategories.ELECTROMASTER.get().electricalInterruptionTicks(target) > 0,
                    "Mentally protected targets still use the stupor action gate after electrical damage");
        } finally {
            settings.paralysisDamageEnabled = previousEnabled;
            registry.prepareTagReload(new TagLoader.LoadResult<>(registry.key(), originalTags)).apply();
            target.discard();
        }
    }

    private static CountingCow countingCow(GameTestHelper helper) {
        var target = new CountingCow(helper.getLevel());
        Objects.requireNonNull(target.getAttribute(Attributes.MAX_HEALTH)).setBaseValue(20);
        target.setNoAi(true);
        target.setPos(helper.absoluteVec(new Vec3(4, 2, 5)));
        helper.getLevel().addFreshEntity(target);
        return target;
    }

    private static void verifyDirectEntryValidation(GameTestHelper helper, ServerPlayer attacker) {
        var level = helper.getLevel();
        var target = countingCow(helper);
        var skill = Skills.SINGLE_HIGH_SPEED_ELECTRON_BEAM.get();
        var source = SkillDamageSource.of(attacker, skill, DamageTypes.MELT_DAMAGE);
        try {
            target.setHealth(1);
            helper.assertTrue(SkillDamageUtil.applyDirect(level, target, source, 20),
                    "The first lethal direct hit must complete normally");
            helper.assertTrue(target.dead && target.damageCalls == 1,
                    "The first hit must enter actuallyHurt once and finish vanilla death");

            for (var index = 0; index < 3; index++) {
                helper.assertTrue(!target.hurtServer(level, source, 20),
                        "Forwarded damage to a dead parent must be rejected");
                helper.assertTrue(!SkillDamageUtil.applyDirect(level, target, source, 20),
                        "A lingering direct-damage mark must not hit a corpse");
            }
            helper.assertTrue(target.damageCalls == 1,
                    "Rejected corpse hits must never enter actuallyHurt, even if its exception is caught");
            helper.assertTrue(!AeromanipTargeting.canAffectNegatively(attacker, target),
                    "Airflow must stop selecting a dead target before it is removed");
            helper.assertTrue(target.damageContainers != null && target.damageContainers.isEmpty(),
                    "Rejected hits must leave the damage-container stack empty");
        } finally {
            target.discard();
        }

        target = countingCow(helper);
        try {
            target.setHealth(20);
            for (var amount : new float[]{0, -1, Float.NaN, Float.POSITIVE_INFINITY}) {
                helper.assertTrue(!SkillDamageUtil.applyDirect(level, target, source, amount),
                        "Invalid direct damage must be rejected: " + amount);
                helper.assertTrue(!target.hurtServer(level, source, amount),
                        "Invalid forwarded damage must be rejected: " + amount);
            }
            helper.assertTrue(target.damageCalls == 0 && target.getHealth() == 20,
                    "Invalid amounts must not enter the mutable damage pipeline");
            helper.assertTrue(SkillDamageUtil.applyDirect(level, target, source, 2),
                    "A living target must still accept a valid hit after rejected calls");
            closeTo(helper, target.getHealth(), 18, "Valid damage after rejected calls");
            target.setInvulnerableTime(12);
            target.damageCooldownTime = 20;
            SkillDamageUtil.completeDamageFeedback(target, source, false);
            helper.assertTrue(target.damageCooldownTime == 0 && target.getInvulnerableTime() == 12,
                    "Damage feedback must reset only the damage cooldown");
            helper.assertTrue(!target.hurtServer(level, target.damageSources().generic(), 2),
                    "Temporary invulnerability must still block ordinary damage after feedback");
            closeTo(helper, target.getHealth(), 18, "Temporary invulnerability preserves health");
        } finally {
            target.discard();
        }
    }

    private static void verify(GameTestHelper helper) {
        var attacker = player(helper, "penetration-owner");
        var defender = player(helper, "penetration-target");
        var cow = helper.spawn(EntityTypes.COW, 3, 2, 5);
        cow.setNoAi(true);
        try {
            for (LivingEntity target : List.of(cow, defender)) {
                verifyPenetration(helper, attacker, target);
                verifyAirRoute(helper, attacker, target);
            }
            verifyDischarge(helper, attacker);
            verifyParalysisImmunity(helper, attacker);
            verifyDirectEntryValidation(helper, attacker);
            ProgramDamageGameTests.verify(helper, attacker, cow, defender);
        } finally {
            cow.discard();
            helper.getLevel().getServer().getPlayerList().remove(defender);
            helper.getLevel().getServer().getPlayerList().remove(attacker);
        }
        helper.succeed();
    }

    private static final class CountingCow extends Cow {
        private int damageCalls;

        private CountingCow(ServerLevel level) {
            super(EntityTypes.COW, level);
        }

        @Override
        public void actuallyHurt(ServerLevel level, DamageSource source, float amount) {
            damageCalls++;
            super.actuallyHurt(level, source, amount);
        }
    }

    public record Hit(ResourceKey<DamageType> type, Skill skill) {
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);

        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info) {
            super(info);
        }

        @Override
        public void run(GameTestHelper helper) {
            verify(helper);
        }

        @Override
        public MapCodec<? extends GameTestInstance> codec() {
            return CODEC;
        }

        @Override
        protected MutableComponent typeDescription() {
            return Component.literal("Category penetration and direct air damage");
        }
    }
}
