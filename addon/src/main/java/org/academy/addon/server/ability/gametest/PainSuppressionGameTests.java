package org.academy.addon.server.ability.gametest;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInstance;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.addon.common.mentalout.skills.lv4.PainSuppression;
import org.academy.addon.registry.AddonAbilityCategories;
import org.academy.addon.registry.AddonSkills;
import org.academy.api.common.ability.sovereignty.ControlSovereignty;
import org.academy.api.common.attribute.PlayerAttributes;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.common.gametest.GameTestData;

import java.util.List;
import java.util.Objects;

import static org.academy.AcademyServices.ABILITIES;
import static org.academy.AcademyServices.ABILITY_TESTS;
import static org.academy.AcademyServices.COMBAT;
import static org.academy.AcademyServices.SKILL_ACTIONS;

@EventBusSubscriber
public final class PainSuppressionGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("pain_suppression_test_function");

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent
    private static void registerTests(RegisterGameTestsEvent event) {
        for (var scenario : List.of("toggle", "damage", "cooldown", "direct", "insufficient_cp")) {
            var environment = event.registerEnvironment(AcademyCraft.academy("pain_suppression/" + scenario),
                    new TestEnvironmentDefinition.AllOf(List.of()));
            event.registerTest(AcademyCraft.academy("pain_suppression_" + scenario), new Instance(GameTestData.of(
                    environment, Identifier.withDefaultNamespace("empty"), 80, 0, true,
                    Rotation.NONE, false, 1, 1, false, 16), scenario));
        }
    }

    private static void prepare(GameTestHelper helper, ServerPlayer player) {
        var system = ABILITIES.system(player);
        ABILITY_TESTS.initialize(helper, player, AddonAbilityCategories.MENTALOUT.get(), 4, 1000);
        system.addPlayerSkill(player, AddonSkills.PAIN_SUPPRESSION.get().getKeyString());
        var data = system.getPlayerData(player.getUUID());
        data.setAcademyMaxCp(1000);
        data.getCpData().setMaxCP(1000);
        data.getCpData().setAvailableCP(1000);
        Objects.requireNonNull(player.getAttribute(Attributes.MAX_HEALTH)).setBaseValue(1000);
        player.setHealth(1000);
        PainSuppression.Server.setActive(player, true);
    }

    private static float intensity(ServerPlayer player) {
        return ABILITIES.system(player).getPlayerCalculationIntensity(player.getUUID());
    }

    private static float cp(ServerPlayer player) {
        return ABILITIES.system(player).getPlayerAvailableCP(player.getUUID());
    }

    private static void near(GameTestHelper helper, double expected, double actual, String message) {
        ABILITY_TESTS.check(helper, Math.abs(expected - actual) < 0.001, message + ": expected=" + expected + ", actual=" + actual);
    }

    private static void toggle(GameTestHelper helper, ServerPlayer target) {
        ABILITY_TESTS.check(helper, ControlSovereignty.isSovereign(target), "Pain suppression grants control");
        near(helper, 1000 - 40 * intensity(target), cp(target), "Enabling reserves exactly 40 CP");
        near(helper, 8, target.getAttributeValue(PlayerAttributes.TRUE_RESISTANCE), "Enabling grants 8 resistance immediately");
        PainSuppression.Server.sync(target);
        near(helper, 1000 - 40 * intensity(target), cp(target), "Maintenance must not accumulate");
        Objects.requireNonNull(target.getAttribute(PlayerAttributes.TRUE_RESISTANCE)).setBaseValue(2);
        PainSuppression.Server.setActive(target, false);
        ABILITY_TESTS.check(helper, !ControlSovereignty.isSovereign(target), "Disabling releases control");
        near(helper, 2, target.getAttributeValue(PlayerAttributes.TRUE_RESISTANCE), "Disabling removes only this skill's modifier");
        near(helper, 1000, cp(target), "Disabling releases maintenance CP");
        PainSuppression.Server.setActive(target, true);
        ABILITY_TESTS.initialize(helper, target, SKILL_ACTIONS.electromaster(), 4, 1000);
        PainSuppression.Server.sync(target);
        near(helper, 2, target.getAttributeValue(PlayerAttributes.TRUE_RESISTANCE), "Changing category removes the skill modifier");
        ABILITY_TESTS.check(helper, !ControlSovereignty.isSovereign(target), "Changing category releases control");
    }

    private static void independentHit(GameTestHelper helper, ServerPlayer target, Runnable action, float expectedDamage) {
        target.damageCooldownTime = 0;
        hit(helper, target, action, expectedDamage);
    }

    private static void hit(GameTestHelper helper, ServerPlayer target, Runnable action, float expectedDamage) {
        var health = target.getHealth();
        var beforeCp = cp(target);
        action.run();
        var damage = health - target.getHealth();
        near(helper, expectedDamage, damage, "Final health loss must follow real resistance");
        near(helper, PainSuppression.damageCpCost(damage) * intensity(target), beforeCp - cp(target),
                "Each hit must charge once, using final damage");
    }

    private static void damage(GameTestHelper helper, ServerPlayer target) {
        var source = target.damageSources().generic();
        independentHit(helper, target, () -> target.hurtServer(helper.getLevel(), source, 10), 2);
        independentHit(helper, target, () -> target.hurtServer(helper.getLevel(), source, 15), 3);
        independentHit(helper, target, () -> target.hurtServer(helper.getLevel(), source, 200), 40);
        Objects.requireNonNull(target.getAttribute(Attributes.MAX_ABSORPTION)).setBaseValue(20);
        target.setAbsorptionAmount(20);
        independentHit(helper, target, () -> target.hurtServer(helper.getLevel(), source, 5), 0);
        ABILITY_TESTS.check(helper, target.getAbsorptionAmount() < 20, "Absorption must actually intercept the hit");
    }

    private static void cooldown(GameTestHelper helper, ServerPlayer target) {
        var source = target.damageSources().generic();
        hit(helper, target, () -> target.hurtServer(helper.getLevel(), source, 10), 2);
        hit(helper, target, () -> target.hurtServer(helper.getLevel(), source, 15), 1);
        hit(helper, target, () -> target.hurtServer(helper.getLevel(), source, 35), 4);
        hit(helper, target, () -> target.hurtServer(helper.getLevel(), source, 35), 0);
    }

    private static void direct(GameTestHelper helper, ServerPlayer target, ServerPlayer attacker) {
        var arc = SkillDamageSource.of(attacker, SKILL_ACTIONS.arcGenerate());
        independentHit(helper, target, () -> target.hurtServer(helper.getLevel(), arc, 15), 3);
        var melt = SkillDamageSource.of(attacker, SKILL_ACTIONS.singleHighSpeedElectronBeam());
        independentHit(helper, target, () -> target.hurtServer(helper.getLevel(), melt, 10), 10);
        var cta = SkillDamageSource.of(attacker, AddonSkills.MIND_DESTRUCTION.get(), COMBAT.ctaDamage());
        independentHit(helper, target, () -> COMBAT.applyVerifiedTrueHealth(target, cta, 20), 7.2f);
    }

    private static void insufficientCp(GameTestHelper helper, ServerPlayer target) {
        var system = ABILITIES.system(target);
        system.getPlayerData(target.getUUID()).getCpData().setAvailableCP(1);
        target.hurtServer(helper.getLevel(), target.damageSources().generic(), 15);
        ABILITY_TESTS.check(helper, !AddonSkills.PAIN_SUPPRESSION.get().isEnabled(target), "Unaffordable damage charge must disable the skill");
        ABILITY_TESTS.check(helper, !ControlSovereignty.isSovereign(target), "Failed payment releases control immediately");
        near(helper, 0, target.getAttributeValue(PlayerAttributes.TRUE_RESISTANCE), "Failed payment must remove resistance immediately");
        near(helper, 1 + 40 * intensity(target), cp(target), "Failed payment must release maintenance without creating negative CP");
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                TestData.CODEC.forGetter(Instance::info),
                Codec.STRING.fieldOf("scenario").forGetter(value -> value.scenario)
        ).apply(instance, Instance::new));
        private final String scenario;

        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info, String scenario) {
            super(info);
            this.scenario = scenario;
        }

        @Override
        public void run(GameTestHelper helper) {
            var target = ABILITY_TESTS.player(helper, 2);
            var attacker = ABILITY_TESTS.player(helper, 8);
            try {
                prepare(helper, target);
                switch (scenario) {
                    case "toggle" -> toggle(helper, target);
                    case "damage" -> damage(helper, target);
                    case "cooldown" -> cooldown(helper, target);
                    case "direct" -> direct(helper, target, attacker);
                    case "insufficient_cp" -> insufficientCp(helper, target);
                    default -> throw new IllegalArgumentException(scenario);
                }
                helper.succeed();
            } finally {
                var players = helper.getLevel().getServer().getPlayerList();
                players.remove(target);
                players.remove(attacker);
            }
        }

        @Override
        public MapCodec<? extends GameTestInstance> codec() {
            return CODEC;
        }

        @Override
        protected MutableComponent typeDescription() {
            return Component.literal("Pain suppression final damage regression");
        }
    }
}
