package org.academy.internal.server.entity.gametest;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.server.ability.AbilityCpAccount;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.damage.HealthDamageObservations;
import org.academy.api.server.damage.HealthLossGuards;
import org.academy.api.server.entity.VitalSuppressionService;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.skills.lv5.CrossingTheAbyss;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.world.damagesource.*;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Tests the enabled passive against the real ordinary and direct damage paths. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class AbyssDamageGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("abyss_damage_function");

    @SubscribeEvent public static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> DamageTest.CODEC);
    }

    @SubscribeEvent public static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(AcademyCraft.academy("abyss_damage"),
                new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("abyss_damage"), new DamageTest(new TestData<>(environment,
                Identifier.withDefaultNamespace("empty"), 100, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static void verify(GameTestHelper helper) {
        var level = helper.getLevel();
        var profile = new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "abyss-damage");
        var cookie = net.minecraft.server.network.CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        new io.netty.channel.embedded.EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.connection.markClientLoaded();
        player.setNoGravity(true);
        var entities = new ArrayList<Cow>();
        var guardKey = AcademyCraft.academy("abyss_damage_guard");
        try {
            var system = AbilitySystemServer.getSystem(player);
            system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.ACCELERATOR.get());
            system.setPlayerLevel(player.getUUID(), 5);
            system.addPlayerSkill(player, Skills.CROSSING_THE_ABYSS.get().getKeyString());
            var data = system.getPlayerData(player.getUUID());
            data.setAcademyMaxCp(1000);
            data.getCpData().setMaxCP(1000);
            data.getCpData().setAvailableCP(1000);
            Skills.CROSSING_THE_ABYSS.get().toggle(player);
            player.setData(AttachmentTypes.CROSSING_THE_ABYSS_ACTIVE.get(), true);
            helper.assertTrue(CrossingTheAbyss.Server.isActive(player), "Abyss passive could not be enabled");

            var melee = cow(helper, entities);
            var attack = player.damageSources().playerAttack(player);
            melee.hurtServer(level, attack, 4);
            assertSuppressed(helper, melee, 36, "Ordinary melee");
            melee.invulnerableTime = 0;
            melee.hurtServer(level, attack, 3);
            assertSuppressed(helper, melee, 33, "Second ordinary hit");

            var projectile = cow(helper, entities);
            var arrow = new Arrow(EntityTypes.ARROW, level);
            arrow.setOwner(player);
            projectile.hurtServer(level, player.damageSources().arrow(arrow, player), 5);
            assertSuppressed(helper, projectile, 35, "Owned projectile");

            var direct = cow(helper, entities);
            var skillSource = SkillDamageSource.of(player, Skills.WHITE_WING.get(), DamageTypes.CTA);
            new CTAEntityActuallyHurt(direct).actuallyHurt(skillSource, 6, true);
            assertSuppressed(helper, direct, 34, "Another skill's direct damage");
            verifyConstantDamage(helper, entities, attack, skillSource);
            CustomCombatPoolChecks.verify(helper, player);

            var reflected = cow(helper, entities);
            var reflectedSource = ReflectedSkillDamageSource.from(attack, player, Skills.WHITE_WING.get(), melee);
            reflected.hurtServer(level, reflectedSource, 4);
            assertSuppressed(helper, reflected, 36, "Reflected damage");

            var protectedTarget = cow(helper, entities);
            var cp = new AbilityCpAccount(24);
            HealthLossGuards.set(protectedTarget, guardKey, cp, 6, true);
            protectedTarget.hurtServer(level, attack, 4);
            helper.assertTrue(protectedTarget.getHealth() == 36 && cp.current() == 0
                            && VitalSuppressionService.isSuppressed(protectedTarget),
                    "Resource rejection of the physical write cancelled intended abyss damage");
            HealthLossGuards.set(protectedTarget, guardKey, new AbilityCpAccount(12), 6, true);
            protectedTarget.invulnerableTime = 0;
            protectedTarget.hurtServer(level, attack, 5);
            assertSuppressed(helper, protectedTarget, 31, "Partly resource-absorbed intended hit without double subtraction");

            var shielded = cow(helper, entities);
            shielded.getAttribute(Attributes.MAX_ABSORPTION).setBaseValue(20);
            shielded.setAbsorptionAmount(8);
            shielded.hurtServer(level, attack, 3);
            helper.assertTrue(shielded.getHealth() == 40 && shielded.getAbsorptionAmount() == 5
                            && org.academy.api.server.entity.ShieldSuppressionService.isSuppressed(shielded)
                            && !VitalSuppressionService.isSuppressed(shielded),
                    "Shield-only hit must reduce the shield ceiling without subtracting health");
            shielded.setAbsorptionAmount(20);
            helper.assertTrue(shielded.getAbsorptionAmount() == 5, "Shield recovery bypassed its independent ceiling");
            shielded.invulnerableTime = 0;
            shielded.hurtServer(level, attack, 8);
            assertSuppressed(helper, shielded, 37, "Damage beyond the remaining shield");
            shielded.setAbsorptionAmount(20);
            helper.assertTrue(shielded.getAbsorptionAmount() == 0, "An exhausted shield recovered during suppression");

            var canceled = cow(helper, entities);
            Consumer<LivingIncomingDamageEvent> cancel = event -> {
                if (event.getEntity() == canceled) event.setCanceled(true);
            };
            NeoForge.EVENT_BUS.addListener(cancel);
            try { canceled.hurtServer(level, attack, 8); }
            finally { NeoForge.EVENT_BUS.unregister(cancel); }
            helper.assertTrue(canceled.getHealth() == 32 && VitalSuppressionService.isSuppressed(canceled),
                    "Incoming cancellation erased intended abyss damage");
            DamageCompletionDeclaration.publish(canceled, attack, 8, 8);
            helper.assertTrue(canceled.getHealth() == 32,
                    "Output-only damage declaration deducted the same intent again");

            var canceledDirect = cow(helper, entities);
            Consumer<LivingIncomingDamageEvent> cancelDirect = event -> {
                if (event.getEntity() == canceledDirect) event.setCanceled(true);
            };
            NeoForge.EVENT_BUS.addListener(cancelDirect);
            try {
                helper.assertTrue(new CTAEntityActuallyHurt(canceledDirect).actuallyHurt(skillSource, 9, true),
                        "CTA failed to submit its accepted health write after a cancelled incoming notification");
                assertSuppressed(helper, canceledDirect, 31, "CTA after incoming-damage cancellation");
            } finally { NeoForge.EVENT_BUS.unregister(cancelDirect); }

            var deathCanceled = cow(helper, entities);
            Consumer<net.neoforged.neoforge.event.entity.living.LivingDeathEvent> cancelDeath = event -> {
                if (event.getEntity() != deathCanceled) return;
                event.setCanceled(true);
                deathCanceled.setHealth(40);
            };
            NeoForge.EVENT_BUS.addListener(cancelDeath);
            try {
                new CTAEntityActuallyHurt(deathCanceled).actuallyHurt(skillSource, 40, true);
                helper.assertTrue(deathCanceled.getHealth() == 0 && VitalSuppressionService.isSuppressed(deathCanceled),
                        "Cancelled death or health rewrite undid the already committed zero-health ceiling");
            } finally { NeoForge.EVENT_BUS.unregister(cancelDeath); }

            var unrelated = cow(helper, entities);
            unrelated.hurtServer(level, player.damageSources().generic(), 4);
            helper.assertTrue(!VitalSuppressionService.isSuppressed(unrelated), "Unowned environmental damage inherited a player");
            helper.assertTrue(Float.isNaN(HealthDamageObservations.committedDamageHealth(melee, attack)),
                    "Completed damage leaked a receipt into the next action");
            CrossingTheAbyss.Server.forceDeactivate(player);
            helper.assertTrue(!VitalSuppressionService.isSuppressed(melee), "Switching off retained an owned suppression");
            shielded.setAbsorptionAmount(8);
            helper.assertTrue(shielded.getAbsorptionAmount() == 8
                            && !org.academy.api.server.entity.ShieldSuppressionService.isSuppressed(shielded),
                    "Switching off retained an owned shield suppression");
            melee.heal(40);
            helper.assertTrue(melee.getHealth() == 40, "Health did not unlock after switching off");
            helper.succeed();
        } finally {
            CrossingTheAbyss.Server.forceDeactivate(player);
            for (var entity : entities) {
                HealthLossGuards.set(entity, guardKey, new AbilityCpAccount(0), 6, false);
                entity.discard();
            }
            level.getServer().getPlayerList().remove(player);
        }
    }

    private static void verifyConstantDamage(GameTestHelper helper, List<Cow> entities,
                                             DamageSource attack, DamageSource skillSource) {
        boolean agent = net.neoforged.fml.ModList.get().isLoaded("academy_inverse_reasoning");
        var accessor = org.academy.mixin.common.LivingHealthDataAccessor.academy$healthAccessor();
        var direct = constantCow(helper, entities);
        boolean accepted = new CTAEntityActuallyHurt(direct).actuallyHurt(skillSource, 6, true);
        helper.assertTrue(direct.getEntityData().get(accessor) == 34,
                "First direct hit did not reach constant-reader physical storage");
        if (agent) {
            helper.assertTrue(accepted, "First constant-reader CTA hit was rejected after its accepted write");
            assertSuppressed(helper, direct, 34, "Constant-reader first direct hit");
            helper.assertTrue(new CTAEntityActuallyHurt(direct).actuallyHurt(skillSource, 4, true),
                    "Second constant-reader direct hit was rejected");
            assertSuppressed(helper, direct, 30, "Constant-reader repeated direct hit");
        } else {
            helper.assertTrue(accepted && VitalSuppressionService.isSuppressed(direct) && direct.getHealth() == 40
                            && CTAEntityActuallyHurt.readTrueHealth(direct) == 34,
                    "Compatibility mode lost its API projection or pretended to replace the unsupported getter");
        }

        var ordinary = constantCow(helper, entities);
        ordinary.hurtServer(helper.getLevel(), attack, 5);
        helper.assertTrue(ordinary.getEntityData().get(accessor) == 35,
                "Ordinary damage did not commit constant-reader physical health");
        if (agent) assertSuppressed(helper, ordinary, 35, "Constant-reader ordinary hit");
        else helper.assertTrue(VitalSuppressionService.isSuppressed(ordinary)
                        && CTAEntityActuallyHurt.readTrueHealth(ordinary) == 35 && ordinary.getHealth() == 40,
                "Compatibility mode lost intended health projection");

        var rejected = constantCow(helper, entities);
        rejected.rejectWrites = true;
        var protection = AcademyCraft.academy("abyss_constant_guard");
        var account = new AbilityCpAccount(2);
        HealthLossGuards.set(rejected, protection, account, 1, true);
        try {
            helper.assertTrue(new CTAEntityActuallyHurt(rejected).actuallyHurt(skillSource, 6, true),
                    "A no-op setter cancelled intended abyss damage");
            helper.assertTrue(account.current() == 2 && rejected.getHealth() == (agent ? 34 : 40)
                            && rejected.getEntityData().get(accessor) == 40
                            && VitalSuppressionService.isSuppressed(rejected)
                            && CTAEntityActuallyHurt.readTrueHealth(rejected) == 34,
                    "Forced projection was cancelled by a rejected physical write or incorrectly charged protection");
            helper.assertTrue(new CTAEntityActuallyHurt(rejected).actuallyHurt(skillSource, 4, true)
                            && CTAEntityActuallyHurt.readTrueHealth(rejected) == 30,
                    "Rejected setter did not permit a second independent intended subtraction");
        } finally {
            HealthLossGuards.set(rejected, protection, account, 1, false);
        }
    }

    private static ConstantDamageCow constantCow(GameTestHelper helper, List<Cow> entities) {
        var cow = new ConstantDamageCow(helper.getLevel());
        cow.setNoAi(true);
        cow.setNoGravity(true);
        cow.getAttribute(Attributes.MAX_HEALTH).setBaseValue(40);
        cow.setHealth(40);
        cow.setPos(helper.absoluteVec(new net.minecraft.world.phys.Vec3(6, 4, 4)));
        helper.getLevel().addFreshEntity(cow);
        entities.add(cow);
        return cow;
    }

    private static final class ConstantDamageCow extends Cow {
        private boolean rejectWrites;
        private ConstantDamageCow(net.minecraft.world.level.Level level) { super(EntityTypes.COW, level); }
        @Override public float getHealth() { return 40; }
        @Override public void setHealth(float health) { if (!rejectWrites) super.setHealth(health); }
    }

    private static Cow cow(GameTestHelper helper, List<Cow> entities) {
        var cow = helper.spawn(EntityTypes.COW, 4, 4, 4);
        cow.setNoAi(true);
        cow.setNoGravity(true);
        cow.getAttribute(Attributes.MAX_HEALTH).setBaseValue(40);
        cow.setHealth(40);
        entities.add(cow);
        return cow;
    }

    private static void assertSuppressed(GameTestHelper helper, Cow target, float expected, String path) {
        helper.assertTrue(Math.abs(target.getHealth() - expected) < .001 && VitalSuppressionService.isSuppressed(target),
                path + " missed suppression or changed the settled damage: " + target.getHealth());
        target.heal(40);
        target.setHealth(40);
        helper.assertTrue(Math.abs(target.getHealth() - expected) < .001, path + " allowed health recovery");
    }

    private static final class DamageTest extends GameTestInstance {
        private static final MapCodec<DamageTest> CODEC = TestData.CODEC.xmap(DamageTest::new, DamageTest::info);
        private DamageTest(TestData<Holder<TestEnvironmentDefinition<?>>> info) { super(info); }
        @Override public void run(GameTestHelper helper) { verify(helper); }
        @Override public MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected MutableComponent typeDescription() { return Component.literal("Abyss all-damage passive"); }
    }
}
