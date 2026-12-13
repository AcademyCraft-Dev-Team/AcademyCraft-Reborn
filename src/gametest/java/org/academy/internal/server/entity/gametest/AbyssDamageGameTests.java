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
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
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
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.ability.accelerator.reflection.VectorHealthLedger;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.entitycontrol.EntityControlApi;
import org.academy.internal.common.world.damagesource.*;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Tests the enabled passive against the real ordinary and direct damage paths. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class AbyssDamageGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("abyss_damage_function");
    private static final Identifier REFLECTION_CASE = AcademyCraft.academy("abyss_vector_reflection");

    @SubscribeEvent public static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> DamageTest.CODEC);
    }

    @SubscribeEvent public static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(AcademyCraft.academy("abyss_damage"),
                new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("abyss_damage"), new DamageTest(new TestData<>(environment,
                Identifier.withDefaultNamespace("empty"), 100, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
        var reflection = event.registerEnvironment(REFLECTION_CASE, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(REFLECTION_CASE, new DamageTest(new TestData<>(reflection,
                Identifier.withDefaultNamespace("empty"), 100, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static void verify(GameTestHelper helper, boolean reflectionCase) {
        var level = helper.getLevel();
        boolean inverse = net.neoforged.fml.ModList.get().isLoaded("academy_inverse_reasoning");
        // Inverse Reasoning reserves Abyss access for explicitly authorized test actors.
        var profile = new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), inverse ? "Dusk_ark" : "abyss-damage");
        var cookie = net.minecraft.server.network.CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND) {
            @Override public boolean isMemoryConnection() { return true; }
        };
        new io.netty.channel.embedded.EmbeddedChannel(connection);
        net.neoforged.neoforge.network.registration.NetworkRegistry.configureMockConnection(connection);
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
            if (!Skills.CROSSING_THE_ABYSS.get().isEnabled(player)) Skills.CROSSING_THE_ABYSS.get().toggle(player);
            player.setData(AttachmentTypes.CROSSING_THE_ABYSS_ACTIVE.get(), true);
            helper.assertTrue(CrossingTheAbyss.Server.isActive(player), "Abyss passive could not be enabled");

            var attack = player.damageSources().playerAttack(player);
            var skillSource = SkillDamageSource.of(player, Skills.WHITE_WING.get(), DamageTypes.CTA);
            if (reflectionCase) {
                verifyReflection(helper, player, attack, skillSource);
                helper.succeed();
                return;
            }
            var melee = cow(helper, entities);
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
            new CTAEntityActuallyHurt(direct).actuallyHurt(skillSource, 6, true);
            assertSuppressed(helper, direct, 34, "Another skill's direct damage");
            verifyConstantDamage(helper, entities, attack, skillSource);
            CustomCombatPoolChecks.verify(helper, player);
            verifyLethalCompletion(helper, player, entities, skillSource);
            AliceBossDamageChecks.verify(helper, player);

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
                helper.assertTrue(deathCanceled.getHealth() == 0 && !deathCanceled.isAlive()
                                && org.academy.api.server.entity.EntityExecutionService.isTerminal(deathCanceled)
                                && !deathCanceled.isRemoved(),
                        "Cancelled death changed the committed kill or skipped its death animation");
            } finally { NeoForge.EVENT_BUS.unregister(cancelDeath); }

            var unrelated = cow(helper, entities);
            unrelated.hurtServer(level, player.damageSources().generic(), 4);
            helper.assertTrue(!VitalSuppressionService.isSuppressed(unrelated), "Unowned environmental damage inherited a player");
            helper.assertTrue(Float.isNaN(HealthDamageObservations.committedDamageHealth(melee, attack)),
                    "Completed damage leaked a receipt into the next action");
            player.setPos(helper.absoluteVec(new net.minecraft.world.phys.Vec3(4, 4, 1)));
            var firstSeparation = CrossingTheAbyss.Server.trySeparate(player, cow(helper, entities), 1);
            var secondSeparation = CrossingTheAbyss.Server.trySeparate(player, cow(helper, entities), 1);
            helper.assertTrue(firstSeparation != null && secondSeparation != null,
                    "Soul separation retained a cast cooldown between distinct targets");
            helper.assertTrue(data.getCpOccupations().stream().filter(occupation -> !occupation.isPermanent()
                    && occupation.getSkillId().equals(Skills.CROSSING_THE_ABYSS.get().getKeyString())
                    && occupation.getIterationTicks() == 80 && occupation.getAmount() > 0).count() == 2,
                    "Soul separation failed to reserve both long-term CP costs: " + data.getCpOccupations().stream()
                            .map(occupation -> occupation.getSkillId() + "=" + occupation.getAmount() + "/" + occupation.getIterationTicks()).toList());
            helper.assertTrue(Skills.CROSSING_THE_ABYSS.get().getCpCost(0) == 240, "Soul separation base cost differs");
            firstSeparation.cancel();
            secondSeparation.cancel();
            CrossingTheAbyss.Server.forceDeactivate(player);
            helper.assertTrue(!VitalSuppressionService.isSuppressed(melee), "Switching off retained an owned suppression");
            shielded.setAbsorptionAmount(8);
            helper.assertTrue(shielded.getAbsorptionAmount() == 8
                            && !org.academy.api.server.entity.ShieldSuppressionService.isSuppressed(shielded),
                    "Switching off retained an owned shield suppression");
            melee.heal(40);
            helper.assertTrue(melee.getHealth() == 40, "Health did not unlock after switching off");
            helper.assertTrue(Skills.CROSSING_THE_ABYSS.get().getIterationTicks(player) == 80,
                    "Abyss long iteration was capped");
            system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.MELTDOWNER.get());
            var zero = Skills.ZERO_DIMENSION_POINT.get();
            var cut = cow(helper, entities);
            cut.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
            cut.setHealth(100);
            var cutSource = org.academy.api.common.damage.SkillDamageSource.of(player, zero);
            helper.assertTrue(cutSource.is(DamageTypes.ZERO_DIMENSION_POINT)
                    && cutSource.getMsgId().equals("zero_dimension_point"), "Zero dimension reused another damage name");
            int[] declarations = {0};
            Consumer<LivingDamageEvent.Post> declaration = event -> {
                if (event.getEntity() == cut && event.getSource().is(DamageTypes.ZERO_DIMENSION_POINT)) {
                    declarations[0]++;
                    helper.assertTrue(Math.abs(event.getHealthDamage() - 70) < .05,
                            "Zero dimension declared the wrong settled damage");
                }
            };
            NeoForge.EVENT_BUS.addListener(declaration);
            try {
                helper.assertTrue(SkillDamageUtil.apply(player, cut, zero, DamageTypes.ZERO_DIMENSION_POINT,
                        org.academy.internal.common.ability.meltdowner.skills.lv5.ZeroDimensionPoint.calculateDamage(100)),
                        "Zero dimension true health attack failed");
            } finally { NeoForge.EVENT_BUS.unregister(declaration); }
            helper.assertTrue(declarations[0] == 1, "Zero dimension damage declaration was missing or repeated");
            assertSuppressed(helper, cut, 30, "Zero dimension independent suppression");
            cut.heal(100);
            helper.assertTrue(cut.getHealth() == 30, "Zero dimension allowed healing above its ceiling");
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

    private static void verifyReflection(GameTestHelper helper, ServerPlayer attacker,
                                         DamageSource attack, DamageSource direct) {
        var level = helper.getLevel();
        var profile = new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "abyss-reflector");
        var cookie = net.minecraft.server.network.CommonListenerCookie.createInitial(profile, false);
        var defender = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND) {
            @Override public boolean isMemoryConnection() { return true; }
        };
        var channel = new io.netty.channel.embedded.EmbeddedChannel(connection);
        net.neoforged.neoforge.network.registration.NetworkRegistry.configureMockConnection(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, defender, cookie);
        defender.connection.markClientLoaded();
        try {
            defender.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            attacker.setData(AttachmentTypes.PVP_ENABLED.get(), true);
            defender.setData(AttachmentTypes.PVP_ENABLED.get(), true);
            helper.assertTrue(!PvpSetting.shouldPrevent(attacker, defender), "Fixture PVP is disabled");
            var system = AbilitySystemServer.getSystem(defender);
            var id = defender.getUUID();
            system.setPlayerAbilityCategory(id, AbilityCategories.ACCELERATOR.get());
            system.setPlayerLevel(id, 5);
            var reflection = Skills.VECTOR_REFLECTION.get();
            system.addPlayerSkill(defender, reflection.getKeyString());
            var data = system.getPlayerData(id);
            data.setAcademyMaxCp(1000);
            data.getCpData().setMaxCP(1000);
            data.getCpData().setAvailableCP(1000);
            defender.getAttribute(Attributes.MAX_ABSORPTION).setBaseValue(4);
            defender.setAbsorptionAmount(3);
            defender.setHealth(2);
            if (!reflection.isEnabled(defender)) reflection.toggle(defender);
            VectorReflection.Server.maintainProtection(defender);
            helper.assertTrue(VectorReflection.Server.usesFullInstanceProtection(defender)
                            && defender.getHealth() == 2 && defender.getAbsorptionAmount() == 3,
                    "Reflection fixture was not armed at low health");

            float cpBefore = system.getPlayerAvailableCP(id);
            helper.assertTrue(!new CTAEntityActuallyHurt(defender).actuallyHurt(direct, 12, true),
                    "Direct CTA claimed damage after full reflection");
            helper.assertTrue(system.getPlayerAvailableCP(id) < cpBefore, "Direct CTA skipped reflection CP settlement");
            HealthDamageObservations.dispatch(defender, attack, 12, () -> defender.hurtServer(level, attack, 12));
            HealthDamageObservations.dispatch(defender, attack, 12, () -> false);
            helper.assertTrue(defender.getHealth() == 2 && EntityControlApi.getTrueHealth(defender) == 2
                            && VectorHealthLedger.guardRead(defender, 0) == 2
                            && VectorHealthLedger.guardRead(defender, 20) == 2
                            && defender.isAlive() && !defender.isDeadOrDying()
                            && defender.getAbsorptionAmount() == 3 && !VitalSuppressionService.isSuppressed(defender),
                    "Rejected hit changed protected health, shield or life state");
            reflection.toggle(defender);
            VectorReflection.Server.clearProtection(defender);
            defender.heal(3);
            helper.assertTrue(defender.getHealth() == 5, "Rejected hit left a deferred healing lock");
        } finally {
            VectorReflection.Server.clearProtection(defender);
            level.getServer().getPlayerList().remove(defender);
            channel.finishAndReleaseAll();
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
            helper.assertTrue(((org.academy.internal.common.entitycontrol.HealthOffsetAccess) (Object) direct)
                            .academy$getHealthOffset() == null,
                    "Source-owned suppression was stacked with an independent timed projection");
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

    private static void verifyLethalCompletion(GameTestHelper helper, ServerPlayer player,
                                               List<Cow> entities, DamageSource source) {
        var formula = cow(helper, entities);
        try (var ignored = HealthDamageObservations.begin(formula, source, 8)) {
            HealthDamageObservations.freezeIntendedDamage(formula, source, 6, true);
            try (var nested = HealthDamageObservations.begin(formula, source, 1)) {
                HealthDamageObservations.resolveIntendedDamage(formula, source, 1, true);
            }
        }
        assertSuppressed(helper, formula, 34, "Sealed final formula through a short-circuited original");
        var refusesHurt = new Cow(EntityTypes.COW, helper.getLevel()) {
            @Override public boolean hurtServer(net.minecraft.server.level.ServerLevel level, DamageSource hit, float amount) {
                return false;
            }
        };
        refusesHurt.setNoAi(true);
        refusesHurt.getAttribute(Attributes.MAX_HEALTH).setBaseValue(40);
        refusesHurt.setHealth(40);
        refusesHurt.setPos(formula.position());
        helper.getLevel().addFreshEntity(refusesHurt);
        entities.add(refusesHurt);
        helper.assertTrue(org.academy.api.common.damage.DamageComposition.hurt(refusesHurt, helper.getLevel(), source, 7, 0),
                "Owned damage call site lost a target override that never called super");
        assertSuppressed(helper, refusesHurt, 33, "Target override bypassing base hurtServer");
        var fake = new org.academy.api.server.damage.LivingDamageIntentEvent(formula, source, 40, 0, 40, true);
        fake.markProjectionApplied();
        helper.assertTrue(!HealthDamageObservations.deferLethalCompletion(fake, player, TYPE, () -> true),
                "A manually constructed event authorized lethal completion outside an actual damage scope");

        var normal = lethalCow(helper, entities);
        new CTAEntityActuallyHurt(normal).actuallyHurt(source, 50, true);
        helper.assertTrue(normal.lootCalls == 1 && normal.deathCalls == 1 && !normal.isAlive() && !normal.isRemoved(),
                "Lethal completion repeated normal death/loot or skipped its death animation");
        normal.die(source);
        helper.assertTrue(normal.lootCalls == 1, "A terminal instance emitted duplicate loot");

        var resetsDead = lethalCow(helper, entities);
        resetsDead.resetDeadAfterDeath = true;
        new CTAEntityActuallyHurt(resetsDead).actuallyHurt(source, 50, true);
        helper.assertTrue(resetsDead.deathCalls == 1 && resetsDead.lootCalls == 1 && !resetsDead.isAlive(),
                "A rewritten dead flag replayed a death/loot procedure already completed in this hit");

        var refused = lethalCow(helper, entities);
        refused.refuseDeath = true;
        refused.refuseRemoval = true;
        try (var ignored = HealthDamageObservations.begin(refused, source, 50)) {
            HealthDamageObservations.freezeIntendedDamage(refused, source, 50, true);
            ForeignDeathRecorder.record(refused);
            // Represents a damage override returning without calling its original body.
        }
        helper.assertTrue(refused.deathCalls == 1 && refused.lootCalls == 1
                        && org.academy.api.server.entity.EntityExecutionService.isTerminal(refused)
                        && !refused.isAlive() && !refused.isRemoved(),
                "Lethal projection did not finish a refusing death/removal implementation exactly once");
        helper.assertTrue(org.academy.api.server.entity.EntityExecutionService.authorize(
                player, refused, source, TYPE, 5) == null, "Terminal target entered active separation preparation");

        var changedIdentity = lethalCow(helper, entities);
        int originalId = changedIdentity.getId();
        try {
            try (var ignored = HealthDamageObservations.begin(changedIdentity, source, 50)) {
                HealthDamageObservations.commitIntendedDamage(changedIdentity, source);
                changedIdentity.setId(originalId + 1_000_000);
            }
            helper.assertTrue(!org.academy.api.server.entity.EntityExecutionService.isTerminal(changedIdentity)
                            && changedIdentity.deathCalls == 0,
                    "A stale lethal receipt accepted a changed entity identity");
        } finally {
            changedIdentity.setId(originalId);
        }
    }

    private static LethalCow lethalCow(GameTestHelper helper, List<Cow> entities) {
        var cow = new LethalCow(helper.getLevel());
        cow.setNoAi(true);
        cow.setNoGravity(true);
        cow.getAttribute(Attributes.MAX_HEALTH).setBaseValue(40);
        cow.setHealth(40);
        cow.setPos(helper.absoluteVec(new net.minecraft.world.phys.Vec3(9, 4, 4)));
        helper.getLevel().addFreshEntity(cow);
        entities.add(cow);
        return cow;
    }

    private static final class LethalCow extends Cow {
        private boolean refuseDeath, refuseRemoval, resetDeadAfterDeath;
        private int deathCalls, lootCalls;
        private LethalCow(net.minecraft.world.level.Level level) { super(EntityTypes.COW, level); }
        @Override public void die(DamageSource source) {
            deathCalls++;
            if (!refuseDeath) super.die(source);
            if (resetDeadAfterDeath) ((org.academy.mixin.common.LivingEntityDamageInvoker) (Object) this).academy$setDead(false);
        }
        @Override public void remove(net.minecraft.world.entity.Entity.RemovalReason reason) {
            if (!refuseRemoval) super.remove(reason);
        }
        @Override public void dropAllDeathLoot(net.minecraft.server.level.ServerLevel level, DamageSource source) {
            lootCalls++;
            super.dropAllDeathLoot(level, source);
        }
    }

    private static final class ForeignDeathRecorder extends ClassLoader {
        private static final Class<?> TYPE = new ForeignDeathRecorder().define();
        private ForeignDeathRecorder() { super(AbyssDamageGameTests.class.getClassLoader()); }
        static void record(net.minecraft.world.entity.LivingEntity target) {
            try { TYPE.getMethod("record", net.minecraft.world.entity.LivingEntity.class).invoke(null, target); }
            catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
        }
        private Class<?> define() {
            try {
                var writer = new org.objectweb.asm.ClassWriter(0);
                String name = "org/academy/fixture/UntrustedDeathRecorder";
                writer.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                        name, null, "java/lang/Object", null);
                var method = writer.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                        "record", "(Lnet/minecraft/world/entity/LivingEntity;)V", null, null);
                method.visitCode();
                method.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
                method.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC,
                        "org/academy/api/server/damage/HealthDamageObservations", "recordDeathCompleted",
                        "(Lnet/minecraft/world/entity/LivingEntity;)V", false);
                method.visitInsn(org.objectweb.asm.Opcodes.RETURN);
                method.visitMaxs(1, 1);
                method.visitEnd();
                writer.visitEnd();
                byte[] bytes = writer.toByteArray();
                var domain = new java.security.ProtectionDomain(new java.security.CodeSource(
                        java.net.URI.create("file:/untrusted-death-fixture.jar").toURL(),
                        (java.security.cert.Certificate[]) null), null);
                return defineClass(name.replace('/', '.'), bytes, 0, bytes.length, domain);
            } catch (Exception failure) { throw new IllegalStateException(failure); }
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
        @Override public void run(GameTestHelper helper) {
            verify(helper, info().environment().unwrapKey().map(key -> key.identifier().equals(REFLECTION_CASE)).orElse(false));
        }
        @Override public MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected MutableComponent typeDescription() { return Component.literal("Abyss all-damage passive"); }
    }
}
