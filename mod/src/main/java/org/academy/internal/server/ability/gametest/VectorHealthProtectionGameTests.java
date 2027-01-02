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
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.gametest.GameTestData;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.reflection.VectorAttackScope;
import org.academy.internal.common.ability.accelerator.reflection.VectorHealthLedger;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.world.damagesource.TrueDamageCompatibility;
import org.academy.internal.server.ability.AbilitySystemServer;
import org.apache.commons.lang3.tuple.Pair;

import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

import static org.academy.internal.server.ability.gametest.HostileTargetGameTests.check;
import static org.academy.internal.server.ability.gametest.HostileTargetGameTests.player;

@EventBusSubscriber
public final class VectorHealthProtectionGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("vector_health_coremod_test_function");

    private VectorHealthProtectionGameTests() {
    }

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent
    private static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(AcademyCraft.academy("vector_health_coremod"),
                new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("vector_health_coremod"), new Instance(GameTestData.of(
                environment, Identifier.withDefaultNamespace("empty"), 80, 0, true,
                Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static void near(GameTestHelper helper, float expected, float actual, String message) {
        check(helper, Math.abs(expected - actual) < 0.001f,
                message + ": expected=" + expected + ", actual=" + actual);
    }

    private static void run(GameTestHelper helper, ServerPlayer player) {
        var system = AbilitySystemServer.getSystem(player);
        var id = player.getUUID();
        system.setPlayerAbilityCategory(id, AbilityCategories.ACCELERATOR.get());
        system.setPlayerLevel(id, 4);
        system.addPlayerSkill(player, Skills.VECTOR_REFLECTION.get().getKeyString());
        var data = system.getPlayerData(id);
        data.setAcademyMaxCp(1000);
        data.getCpData().setMaxCP(1000);
        data.getCpData().setAvailableCP(1000);
        Objects.requireNonNull(player.getAttribute(Attributes.MAX_HEALTH)).setBaseValue(40);
        player.setHealth(20);

        var skill = Skills.VECTOR_REFLECTION.get();
        skill.toggle(player);
        check(helper, VectorReflection.Server.usesFullInstanceProtection(player),
                "Vector Reflection did not activate");
        player.damageCooldownTime = 20;
        player.setInvulnerableTime(12);
        VectorReflection.Server.maintainProtection(player);
        check(helper, player.damageCooldownTime == 0 && player.getInvulnerableTime() == 12,
                "Vector maintenance must clear hurt cooldown without removing temporary invulnerability");
        player.setInvulnerableTime(0);
        near(helper, 20, player.getHealth(), "initial guarded health");
        var initial = player.getData(AttachmentTypes.VECTOR_OWNER_HEALTH);
        check(helper, initial.active() && initial.health() == 20 && initial.maximum() == 40, "missing initial owner state");
        verifyAttackScope(helper, player);

        player.setHealth(5);
        near(helper, 20, player.getHealth(), "setHealth reduction");
        var healthId = LivingEntity.DATA_HEALTH_ID;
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
        Objects.requireNonNull(player.getAttribute(Attributes.MAX_HEALTH)).setBaseValue(32);
        VectorReflection.Server.maintainProtection(player);
        var atLimit = player.getData(AttachmentTypes.VECTOR_OWNER_HEALTH);
        check(helper, atLimit.newerThan(reduced, true) && atLimit.maximum() == 32 && atLimit.health() == 32,
                "legitimate maximum change not synchronized");
        near(helper, 32, player.getEntityData().get(healthId), "stored health after maximum change");

        skill.toggle(player);
        VectorReflection.Server.clearProtection(player);
        check(helper, !VectorAttackScope.blockExternalIncrease(player, 0, 1, 1), "restriction stayed guarded after deactivation");
        var released = player.getData(AttachmentTypes.VECTOR_OWNER_HEALTH);
        check(helper, !released.active() && released.newerThan(atLimit, true), "owner state not released");
        near(helper, 32, player.getHealth(), "health rebound after deactivation");
        player.setHealth(5);
        near(helper, 5, player.getHealth(), "ordinary health after deactivation");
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
                VectorAttackScope.query(victim, source, () -> {
                    throw failure;
                });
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

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);

        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info) {
            super(info);
        }

        @Override
        public void run(GameTestHelper helper) {
            var subject = player(helper, 4);
            try {
                VectorHealthProtectionGameTests.run(helper, subject);
                helper.succeed();
            } finally {
                VectorReflection.Server.clearProtection(subject);
                helper.getLevel().getServer().getPlayerList().remove(subject);
            }
        }

        @Override
        public MapCodec<? extends GameTestInstance> codec() {
            return CODEC;
        }

        @Override
        protected MutableComponent typeDescription() {
            return Component.literal("Player health protection");
        }
    }
}
