package org.academy.internal.server.ability.gametest;

import com.mojang.serialization.MapCodec;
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
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.reflection.VectorAttackScope;
import org.academy.internal.common.ability.accelerator.reflection.VectorHealthLedger;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.world.damagesource.TrueDamageCompatibility;
import org.apache.commons.lang3.tuple.Pair;
import org.academy.mixin.common.LivingHealthDataAccessor;
import org.academy.api.server.ability.GravityControl;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.WhiteWing;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.WhiteWingActionsRuntime;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.storage.TagValueOutput;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.NonNull;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import static org.academy.internal.common.entitycontrol.GameTestAttributes.requireAttribute;
import static org.academy.internal.server.ability.gametest.HostileTargetGameTests.check;
import static org.academy.internal.server.ability.gametest.HostileTargetGameTests.player;

/** Exercises the transformed parent getter together with the real synced health data item. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class VectorHealthCoremodGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("vector_health_coremod_test_function");

    private VectorHealthCoremodGameTests() {
    }

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent
    private static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(AcademyCraft.academy("vector_health_coremod"),
                new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("vector_health_coremod"), new Instance(new TestData<>(
                environment, Identifier.withDefaultNamespace("empty"), 80, 0, true,
                Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static void near(GameTestHelper helper, float expected, float actual, String message) {
        check(helper, Math.abs(expected - actual) < 0.001f,
                message + ": expected=" + expected + ", actual=" + actual);
    }

    private static void run(GameTestHelper helper, ServerPlayer player) {
        try {
            var bridge = Class.forName("org.academy.internal.coremod.transform.VectorVitalityInstrumentation", false,
                    VectorHealthCoremodGameTests.class.getClassLoader());
            var session = (Map<?, ?>) bridge.getMethod("newSession").invoke(null);
            check(helper, session.get("discover") instanceof Function<?, ?>
                    && session.get("transform") instanceof UnaryOperator<?>, "Agent bytecode bridge is not visible");
            if (Boolean.getBoolean("academy.requireVitalityAgent")) {
                var agent = Class.forName("org.academy.inverse.agent.InverseReasoningAgent", false, ClassLoader.getSystemClassLoader());
                var state = (Map<?, ?>) agent.getMethod("inspectVitalityFields").invoke(null);
                check(helper, ((Number) state.get("targets")).intValue() > 0
                        && ((Number) state.get("failures")).longValue() == 0, "Agent field hooks were not prepared");
            }
        } catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
        var system = AbilitySystemServer.getSystem(player);
        var id = player.getUUID();
        system.setPlayerAbilityCategory(id, AbilityCategories.ACCELERATOR.get());
        system.setPlayerLevel(id, 4);
        system.addPlayerSkill(player, Skills.VECTOR_REFLECTION.get().getKeyString());
        var data = system.getPlayerData(id);
        data.setAcademyMaxCp(1000);
        data.getCpData().setMaxCP(1000);
        data.getCpData().setAvailableCP(1000);
        requireAttribute(player, Attributes.MAX_HEALTH).setBaseValue(40);
        player.setHealth(20);
        player.invulnerableTime = 5;

        var skill = Skills.VECTOR_REFLECTION.get();
        skill.toggle(player);
        check(helper, VectorReflection.Server.usesFullInstanceProtection(player),
                "Vector Reflection did not activate");
        VectorReflection.Server.maintainProtection(player);
        check(helper, player.invulnerableTime == 0, "death-admission candidates blocked native state maintenance");
        near(helper, 20, player.getHealth(), "initial guarded health");
        var initial = player.getData(AttachmentTypes.VECTOR_OWNER_HEALTH);
        check(helper, initial.active() && initial.health() == 20 && initial.maximum() == 40, "missing initial owner state");
        verifyAttackScope(helper, player);

        player.setHealth(5);
        near(helper, 20, player.getHealth(), "setHealth reduction");
        var healthId = LivingHealthDataAccessor.academy$healthAccessor();
        player.getEntityData().set(healthId, 3.0f);
        near(helper, 20, player.getHealth(), "synched data reduction");
        near(helper, 20, player.getEntityData().get(healthId), "stored health after rejected write");

        player.setHealth(30);
        near(helper, 30, player.getHealth(), "accepted healing");
        VectorReflection.Server.imaginebreaker(player, 4);
        near(helper, 26, player.getHealth(), "authorized skill damage");
        var reduced = player.getData(AttachmentTypes.VECTOR_OWNER_HEALTH);
        check(helper, reduced.newerThan(initial, true) && reduced.active() && reduced.health() == 26,
                "authorized reduction did not advance the owner state");

        var access = (VectorHealthLedger.Access) player;
        var committed = access.academy$getVectorHealth();
        access.academy$setVectorHealth(null);
        near(helper, 26, VectorHealthLedger.protectedHealth(player), "lost ledger reference");
        check(helper, committed != null && access.academy$getVectorHealth() == committed,
                "lost ledger reference was not rebound to the committed entry");
        player.setHealth(39);
        player.setHealth(43);
        near(helper, 39, player.getHealth(), "out-of-range direct write");
        player.heal(4);
        near(helper, 40, player.getHealth(), "healing above maximum");
        near(helper, 40, player.getEntityData().get(healthId), "stored health after capped healing");
        player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(32);
        VectorReflection.Server.maintainProtection(player);
        var atLimit = player.getData(AttachmentTypes.VECTOR_OWNER_HEALTH);
        check(helper, atLimit.newerThan(reduced, true) && atLimit.maximum() == 32 && atLimit.health() == 32,
                "legitimate maximum change not synchronized");
        near(helper, 32, player.getEntityData().get(healthId), "stored health after maximum change");

        var auxiliary = new AuxiliaryVitals(player);
        auxiliary.set(0);
        check(helper, auxiliary.health == 20, "auxiliary health field lost protection");
        auxiliary.set(25);
        check(helper, auxiliary.health == 25, "auxiliary healing was rejected");
        auxiliary.set(Double.NaN);
        check(helper, auxiliary.health == 25, "auxiliary nonfinite health was accepted");
        var capacity = player.getAttribute(Attributes.ATTACK_DAMAGE);
        capacity.setBaseValue(7);
        check(helper, capacity.getValue() == 7, "reflection blocked initializing a shared attribute cache");
        capacity.setBaseValue(4);
        check(helper, capacity.getValue() == 4, "reflection blocked lowering a shared attribute");
        auxiliary.reserve(0);
        check(helper, auxiliary.reserve == 20, "a writable component of a computed death pool lost protection");
        auxiliary.reserve(30);
        check(helper, auxiliary.reserve == 30, "replenishing a computed death pool was rejected");
        auxiliary.increasing = 100;
        check(helper, auxiliary.increasing == 0, "increasing death counter bypassed protection");
        auxiliary.increasing = -5;
        check(helper, auxiliary.increasing == -5, "safe decreasing counter write was rejected");
        auxiliary.negative = -100;
        check(helper, auxiliary.negative == 10, "negative death threshold bypassed protection");
        auxiliary.negative = 50;
        check(helper, auxiliary.negative == 50, "safe increasing pool write was rejected");
        auxiliary.coded = 37;
        check(helper, auxiliary.coded == 0, "undirected death state bypassed protection");
        auxiliary.narrow = 100;
        auxiliary.small = -100;
        auxiliary.unsigned = 500;
        check(helper, auxiliary.narrow == 0 && auxiliary.small == 10 && auxiliary.unsigned == 0,
                "narrow numeric death states bypassed protection");
        var deathEvents = new int[1];
        Consumer<LivingDeathEvent> listener = event -> {
            if (event.getEntity() == player) { deathEvents[0]++; event.setCanceled(true); }
        };
        NeoForge.EVENT_BUS.addListener(listener);
        try {
            player.die(player.damageSources().generic());
            check(helper, CommonHooks.onLivingDeath(player, player.damageSources().generic()),
                    "direct death hook was admitted");
            check(helper, deathEvents[0] == 0 && player.isAlive(), "protected death reached observers");
        } finally { NeoForge.EVENT_BUS.unregister(listener); }

        verifyWingLifecycle(helper, player);

        skill.toggle(player);
        VectorReflection.Server.clearProtection(player);
        check(helper, !VectorAttackScope.blockExternalIncrease(player, 0, 1, 1), "restriction stayed guarded after deactivation");
        var released = player.getData(AttachmentTypes.VECTOR_OWNER_HEALTH);
        check(helper, !released.active() && released.newerThan(atLimit, true), "owner state not released");
        near(helper, 32, player.getHealth(), "health rebound after deactivation");
        player.setHealth(5);
        near(helper, 5, player.getHealth(), "ordinary health after deactivation");
        auxiliary.set(0);
        check(helper, auxiliary.health == 0, "auxiliary health stayed guarded after deactivation");
        auxiliary.reserve(0);
        check(helper, auxiliary.reserve == 0, "computed death pool stayed guarded after deactivation");
    }

    private static void verifyAttackScope(GameTestHelper helper, ServerPlayer victim) {
        var attacker = player(helper, 8);
        try {
            var source = attacker.damageSources().playerAttack(attacker);
            var system = AbilitySystemServer.getSystem(victim);
            var cp = system.getPlayerAvailableCP(victim.getUUID());
            check(helper, VectorAttackScope.blockExternalIncrease(victim, 0, 1, 1)
                            && VectorAttackScope.blockExternalIncrease(victim, 39, 1, 39)
                            && !VectorAttackScope.blockExternalIncrease(victim, 3, 0, 3)
                            && !VectorAttackScope.blockExternalIncrease(victim, 3, -1, 2)
                            && !VectorAttackScope.blockExternalIncrease(victim, 3, 1, 2)
                            && !VectorAttackScope.blockExternalIncrease(attacker, 0, 1, 1),
                    "external restriction did not distinguish new limits, capped pulses, repayment or other players");
            check(helper, VectorAttackScope.query(victim, source, () ->
                    VectorAttackScope.blockRejectedHit(victim, attacker, source)
                            && !VectorAttackScope.blockRejectedHit(attacker, victim, source)
                            && !VectorAttackScope.blockRejectedHit(victim, attacker, victim.damageSources().generic())
                            && !VectorReflection.Server.hurtServer(victim, victim.level(), source, 20).getLeft()),
                    "query did not isolate the rejected hit");
            check(helper, !VectorAttackScope.blockRejectedHit(victim, attacker, source), "query scope leaked");
            var failure = new IllegalStateException("interrupted query");
            try {
                VectorAttackScope.query(victim, source, () -> { throw failure; });
            } catch (IllegalStateException expected) {
                check(helper, expected == failure && !VectorAttackScope.readOnly(victim, source), "failed query leaked");
            }
            TrueDamageCompatibility.notifyCustomHurt(victim, victim.level(), victim.damageSources().generic(), 20);
            near(helper, cp, system.getPlayerAvailableCP(victim.getUUID()), "probe or query charged CP");
            near(helper, 20, victim.getHealth(), "probe or query changed health");
            var calls = new int[1];
            Supplier<Pair<Boolean, Float>> settle = () -> Pair.of(true, (float) ++calls[0]);
            VectorAttackScope.attack(victim, source, () -> {
                var first = VectorAttackScope.resolve(victim, source, 20, settle);
                check(helper, !VectorAttackScope.blockExternalIncrease(victim, 0, 1, 1), "partial admission was lost");
                VectorAttackScope.attack(victim, source, () -> VectorAttackScope.resolve(victim, source, 20, settle).getLeft());
                check(helper, first == VectorAttackScope.resolve(victim, source, 1, settle), "lost outer admission");
                return false;
            });
            VectorAttackScope.attack(victim, source, () -> VectorAttackScope.resolve(victim, source, 20, settle).getLeft());
            check(helper, calls[0] == 3, "reused source should settle once per attack");
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(attacker);
        }
    }

    private static void verifyWingLifecycle(GameTestHelper helper, ServerPlayer player) {
        player.setNoGravity(false);
        var first = AcademyCraft.academy("gravity_test_one");
        var second = AcademyCraft.academy("gravity_test_two");
        GravityControl.set(player, first, true);
        GravityControl.set(player, second, true);
        var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, player.registryAccess());
        player.saveWithoutId(output);
        check(helper, !output.buildResult().getBooleanOr("NoGravity", false), "temporary gravity leaked into save");
        check(helper, player.isNoGravity(), "saving interrupted active gravity ownership");
        GravityControl.set(player, first, false);
        check(helper, player.isNoGravity(), "releasing one lease removed another");
        GravityControl.set(player, second, false);
        check(helper, !player.isNoGravity(), "gravity baseline was not restored");

        var skill = Skills.WHITE_WING.get();
        AbilitySystemServer.getSystem(player).setPlayerLevel(player.getUUID(), 5);
        AbilitySystemServer.getSystem(player).addPlayerSkill(player, skill.getKeyString());
        skill.toggle(player);
        WhiteWing.Events.onPlayerTick(new PlayerTickEvent.Post(player));
        check(helper, WhiteWing.Server.isActive(player), "white wing did not activate");
        WhiteWing.Events.onLogout(new PlayerEvent.PlayerLoggedOutEvent(player));
        check(helper, skill.isEnabled(player) && !player.isNoGravity(), "logout lost enable state or retained gravity");
        WhiteWing.Events.onPlayerTick(new PlayerTickEvent.Post(player));
        check(helper, WhiteWing.Server.isActive(player), "white wing did not rebuild after suspension");
        long epoch = WhiteWingActionsRuntime.epoch(player);
        WhiteWing.Events.onDimension(new PlayerEvent.PlayerChangedDimensionEvent(player, Level.OVERWORLD, Level.NETHER));
        check(helper, WhiteWing.Server.isActive(player) && WhiteWingActionsRuntime.epoch(player) > epoch,
                "dimension switch lost enable state or reused stale controls");
        WhiteWing.Server.forceDeactivate(player);
        check(helper, !player.isNoGravity(), "white wing retained gravity after deactivation");
    }

    private interface VitalBalance {
        double available();
    }

    private static final class AuxiliaryVitals implements VitalBalance {
        private final Object owner;
        private double health = 20;
        private double reserve = 20;
        private double buffer = 10;
        private int increasing;
        private double negative = 10;
        private long coded;
        private byte narrow;
        private short small = 10;
        private char unsigned;
        AuxiliaryVitals(ServerPlayer owner) { this.owner = owner; }
        void set(double value) { health = value; }
        void reserve(double value) { reserve = value; }
        @Override
        public double available() { return reserve + buffer; }
        void inspectDeath() {
            var player = (ServerPlayer) owner;
            if (increasing >= 100 || negative <= -100) player.die(player.damageSources().generic());
        }
        void inspectCodedDeath() {
            var player = (ServerPlayer) owner;
            if (coded == 37) player.die(player.damageSources().generic());
        }
        void inspectNarrowDeath() {
            var player = (ServerPlayer) owner;
            if (narrow >= 100 || small <= -100 || unsigned == 500) player.die(player.damageSources().generic());
        }
        static void inspectBalanceDeath(VitalBalance balance, ServerPlayer player) {
            if (balance.available() <= 0 || player.getAttributeValue(Attributes.ATTACK_DAMAGE) <= 0) {
                player.die(player.damageSources().generic());
            }
        }
        void damage(double amount) {
            health = Math.max(0, health - amount);
            if (health <= 0) {
                var player = (ServerPlayer) owner;
                player.die(player.damageSources().generic());
            }
        }
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);

        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info) {
            super(info);
        }

        @Override
        public void run(@NonNull GameTestHelper helper) {
            var subject = player(helper, 4);
            try {
                VectorHealthCoremodGameTests.run(helper, subject);
                helper.succeed();
            } finally {
                WhiteWing.Server.forceDeactivate(subject);
                VectorReflection.Server.clearProtection(subject);
                helper.getLevel().getServer().getPlayerList().remove(subject);
            }
        }

        @Override
        public @NonNull MapCodec<? extends GameTestInstance> codec() {
            return CODEC;
        }

        @Override
        protected @NonNull MutableComponent typeDescription() {
            return Component.literal("NeoForge coremod player health protection");
        }
    }
}
