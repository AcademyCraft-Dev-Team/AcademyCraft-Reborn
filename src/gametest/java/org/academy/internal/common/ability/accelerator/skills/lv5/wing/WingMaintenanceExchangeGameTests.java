package org.academy.internal.common.ability.accelerator.skills.lv5.wing;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.MapCodec;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.ReferenceCountUtil;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.Connection;
import net.minecraft.network.VarInt;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.pakcet.SyncAbilityDataPacket;
import org.academy.api.common.ability.pakcet.SyncSkillDataPacket;
import org.academy.api.common.data.AbilityData;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.SkillTuning;
import org.academy.api.server.ability.AbilityActorContext;
import org.academy.api.server.ability.AbilityResourceAccount;
import org.academy.api.server.ability.AbilityCastResult;
import org.academy.api.common.ability.WhiteWingAction;
import org.academy.api.common.ability.vector.WingBladeGeometry;
import org.academy.api.server.damage.HealthLossGuards;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.program.CapturedProgramPlayer;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.server.config.AbilityConfig;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.misaka.api.common.network.packet.S2CPacket;

import java.util.List;
import java.util.UUID;
import java.util.ArrayList;

import static org.academy.internal.common.entitycontrol.GameTestAttributes.requireAttribute;

/** Real player, formal toggle handler and encoded CP/skill synchronization regression. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class WingMaintenanceExchangeGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("wing_maintenance_exchange_function");
    private static final float EPSILON = 1.0E-3f;

    private WingMaintenanceExchangeGameTests() {}

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent
    private static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(TYPE, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("wing_maintenance_exchange"), new Instance(new TestData<>(
                environment, Identifier.withDefaultNamespace("empty"), 60, 0, true,
                Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static void verify(GameTestHelper helper) {
        var config = ((MinecraftServerContext) helper.getLevel().getServer()).getAcademyCraftServer().getAbilityConfig();
        var previous = config.skillSettings("white_wing");
        boolean created = previous == null;
        boolean hadGroup = config.skills.containsKey("accelerator");
        var settings = created ? config.ensureSkill("accelerator", "white_wing") : previous;
        float previousCost = settings.costMultiplier;
        boolean previousEnabled = settings.enabled;
        try {
            settings.enabled = true;
            verifyCase(helper, settings, true);
            verifyCase(helper, settings, false);
            verifyContextAndOverload(helper, settings);
        } finally {
            settings.costMultiplier = previousCost;
            settings.enabled = previousEnabled;
            if (created) {
                var group = config.skills.get("accelerator");
                group.remove("white_wing");
                if (!hadGroup && group.isEmpty()) config.skills.remove("accelerator");
            }
        }
    }

    private static void verifyContextAndOverload(GameTestHelper helper, AbilityConfig.SkillSettings settings) {
        settings.costMultiplier = 1;
        var players = new ArrayList<PlayerFixture>();
        var targets = new ArrayList<LivingEntity>();
        var cleanup = new ArrayList<Runnable>();
        try {
            var fixture = new PlayerFixture(helper, "wing-context");
            players.add(fixture);
            var player = fixture.player;
            var system = fixture.system;
            var skill = Skills.WHITE_WING.get();
            var dummy = new UntrustedAccount();
            var forged = new AbilityActorContext(player, skill, 1_000_000, 1_000_000, 3, dummy);
            var victim = helper.spawn(EntityTypes.COW, 2, 3, 2);
            targets.add(victim);
            victim.setNoAi(true);
            victim.setNoGravity(true);
            requireAttribute(victim, Attributes.MAX_HEALTH).setBaseValue(1000);
            victim.setHealth(1000);
            victim.setPos(WingBladeGeometry.dashPoint(player.position(), player.getLookAngle(), 1.0 / 8, 24));
            float before = system.getPlayerAvailableCP(player.getUUID());
            var dash = WhiteWingActionsRuntime.tryAction(forged, WhiteWingAction.DASH, null, target -> target == victim, 1);
            if (dash == null) throw helper.assertionException(Component.literal("Canonical player dash was rejected"));
            closeTo(helper, system.getPlayerAvailableCP(player.getUUID()), before - actionCost(fixture, WhiteWingAction.DASH),
                    "Forged context bypassed the player's real dash account");
            WhiteWingActionsRuntime.tick(player);
            helper.assertTrue(victim.getHealth() > 0 && victim.getHealth() < 1000,
                    "Dash used the forged damage multiplier or failed to hit its real path");
            dash.stop();

            var ally = helper.spawn(EntityTypes.COW, 3, 3, 2);
            targets.add(ally);
            ally.setNoAi(true);
            ally.setNoGravity(true);
            var scoreboard = helper.getLevel().getScoreboard();
            var team = scoreboard.addPlayerTeam("guard-" + player.getId());
            cleanup.add(() -> scoreboard.removePlayerTeam(team));
            scoreboard.addPlayerToTeam(player.getScoreboardName(), team);
            scoreboard.addPlayerToTeam(ally.getScoreboardName(), team);
            ally.setPos(player.position().add(23, 0, 0));
            before = system.getPlayerAvailableCP(player.getUUID());
            var guard = WhiteWingActionsRuntime.tryAction(forged, WhiteWingAction.GUARD, null, target -> false, 1);
            helper.assertTrue(guard != null, "Canonical area guard was rejected");
            closeTo(helper, system.getPlayerAvailableCP(player.getUUID()), before - actionCost(fixture, WhiteWingAction.GUARD),
                    "Forged guard account replaced the authoritative player's account");
            WhiteWingActionsRuntime.tick(player);
            helper.assertTrue(HealthLossGuards.hasProtection(player) && HealthLossGuards.hasProtection(ally),
                    "Area guard did not protect the caster and the nearby ally");
            ally.setPos(player.position().add(25, 0, 0));
            helper.assertTrue(!HealthLossGuards.hasProtection(ally), "Area guard covered an ally beyond 24 blocks");
            ally.setPos(player.position().add(23, 0, 0));
            float health = ally.getHealth();
            before = system.getPlayerAvailableCP(player.getUUID());
            ally.setHealth(health - 1);
            closeTo(helper, ally.getHealth(), health, "Guard did not absorb the actual health submission");
            var reflection = Skills.VECTOR_REFLECTION.get();
            var intensity = system.getPlayerCalculationIntensity(player.getUUID());
            var milestone = org.academy.internal.common.ability.accelerator.reflection.VectorDefenseProficiency
                    .effectiveMilestone(player, reflection);
            var expected = org.academy.internal.common.ability.accelerator.reflection.VectorDefenseProficiency
                    .calculate(1, before, system.getPlayerMaxCP(player.getUUID()), intensity, milestone, 10, false);
            closeTo(helper, system.getPlayerAvailableCP(player.getUUID()), before
                            - expected.baseCpCost() * intensity * SkillTuning.costMultiplier(player, reflection),
                    "Area guard used the forged White Wing milestone instead of Vector Reflection's costs");
            helper.assertTrue(dummy.calls == 0, "Untrusted context's resource account was queried or mutated");
            helper.assertTrue(skill.getEffectiveProficiencyMilestone(player) == 0, "Fixture unexpectedly gained a real milestone");

            var drain = AbilitySystemServer.resourceAccount(player, skill).debit(system.getPlayerAvailableCP(player.getUUID()));
            if (drain == null) {
                throw helper.assertionException(Component.literal("Real CP depletion reservation was rejected"));
            }
            helper.assertTrue(system.getPlayerStatus(player.getUUID()) == AbilityData.Status.NORMAL,
                    "Provisional debit entered overload before commit");
            drain.commit();
            assertStopped(helper, fixture, ally, "Committed CP depletion");

            // A second actor exhausts CP inside Runtime.tick's pending cast commit, exercising synchronous event reentry.
            var pending = new PlayerFixture(helper, "wing-overload");
            players.add(pending);
            float guardCost = actionCost(pending, WhiteWingAction.GUARD);
            var reserve = AbilitySystemServer.resourceAccount(pending.player, skill)
                    .debit(pending.system.getPlayerAvailableCP(pending.player.getUUID()) - guardCost);
            if (reserve == null) {
                throw helper.assertionException(Component.literal("Pending-commit fixture reservation failed"));
            }
            reserve.commit();
            var pendingGuard = WhiteWingActionsRuntime.tryAction(pending.player, WhiteWingAction.GUARD, null, 1);
            helper.assertTrue(pendingGuard != null && WhiteWingActionsRuntime.epoch(pending.player) >= 0,
                    "Exact-budget guard was not provisionally admitted");
            WhiteWingActionsRuntime.tick(pending.player);
            assertStopped(helper, pending, null, "Guard's first committed cast");

            var standalone = new PlayerFixture(helper, "wing-standalone");
            players.add(standalone);
            WhiteWing.Server.forceDeactivate(standalone.player);
            var factor = new org.academy.api.common.ability.program.ProgramFactor.Collection(List.of(
                    new org.academy.api.common.ability.program.ProgramFactor.Entity(ally.getUUID()),
                    new org.academy.api.common.ability.program.ProgramFactor.Entity(victim.getUUID()),
                    new org.academy.api.common.ability.program.ProgramFactor.Numeric(1)));
            var runtime = new org.academy.internal.common.ability.accelerator.program.ServerAcceleratorProgramRuntime(standalone.player);
            var cast = new org.academy.internal.common.ability.program.ProgramActionTransaction();
            cast.stage(0, runtime.guardEntities(factor));
            helper.assertTrue(cast.commit().successful(), "Program guard rejected the valid collection while wings were off");
            WhiteWingActionsRuntime.tickGuard(standalone.player);
            helper.assertTrue(!WhiteWing.Server.isActive(standalone.player) && !standalone.player.isNoGravity()
                            && !HealthLossGuards.hasProtection(standalone.player)
                            && HealthLossGuards.hasProtection(ally) && HealthLossGuards.hasProtection(victim),
                    "Program guard did not protect exactly the living collection members while wings were off");
            var repeat = new org.academy.internal.common.ability.program.ProgramActionTransaction();
            repeat.stage(0, runtime.guardEntities(factor));
            helper.assertTrue(repeat.commit().successful() && repeat.rollback().successful(),
                    "Immediate program guard recast or rollback failed");
            helper.assertTrue(HealthLossGuards.hasProtection(ally) && HealthLossGuards.hasProtection(victim),
                    "Recasting without a cooldown and rolling it back removed the prior guard");
            cast.release();
            WhiteWingActionsRuntime.close(standalone.player);
            verifyMisakaGuard(helper, standalone, net.minecraft.world.InteractionHand.MAIN_HAND);
            verifyMisakaGuard(helper, standalone, net.minecraft.world.InteractionHand.OFF_HAND);
            helper.runAfterDelay(3, () -> {
                try {
                    assertStopped(helper, fixture, ally, "Natural ticks after CP depletion");
                    assertStopped(helper, pending, null, "Natural ticks after pending commit");
                    helper.succeed();
                } finally {
                    cleanup.forEach(Runnable::run);
                    targets.forEach(LivingEntity::discard);
                    players.forEach(PlayerFixture::close);
                }
            });
        } catch (RuntimeException | Error failure) {
            cleanup.forEach(Runnable::run);
            targets.forEach(LivingEntity::discard);
            players.forEach(PlayerFixture::close);
            throw failure;
        }
    }

    private static void verifyMisakaGuard(GameTestHelper helper, PlayerFixture fixture, net.minecraft.world.InteractionHand hand) {
        var sister = helper.spawn(org.academy.internal.common.world.entity.EntityTypes.MISAKA_SISTER.get(), 6, 3, 2);
        var attacker = helper.spawn(EntityTypes.HUSK, 8, 3, 2);
        sister.setNoAi(true);
        attacker.setNoAi(true);
        var player = fixture.player;
        var damage = attacker.damageSources().mobAttack(attacker);
        var factors = new org.academy.api.common.ability.program.ProgramFactor.Collection(List.of(
                new org.academy.api.common.ability.program.ProgramFactor.Entity(sister.getUUID())));
        var runtime = new org.academy.internal.common.ability.accelerator.program.ServerAcceleratorProgramRuntime(player);
        try {
            var transaction = new org.academy.internal.common.ability.program.ProgramActionTransaction();
            transaction.stage(0, runtime.guardEntities(factors));
            helper.assertTrue(transaction.commit().successful(), "Guard rejected a Misaka target");
            transaction.release();
            WhiteWingActionsRuntime.tickGuard(player);
            var openingCp = fixture.system.getPlayerAvailableCP(player.getUUID());
            for (int i = 0; i < 25; i++) {
                var renewal = new org.academy.internal.common.ability.program.ProgramActionTransaction();
                renewal.stage(0, runtime.guardEntities(factors));
                helper.assertTrue(renewal.commit().successful(), "Repeated program guard failed");
                renewal.release();
            }
            closeTo(helper, fixture.system.getPlayerAvailableCP(player.getUUID()), openingCp,
                    "Repeated program guard charged an additional startup cost");
            var empty = new org.academy.internal.common.ability.program.ProgramActionTransaction();
            empty.stage(0, runtime.guardEntities(new org.academy.api.common.ability.program.ProgramFactor.Collection(List.of())));
            helper.assertTrue(empty.commit().successful() && HealthLossGuards.hasProtection(sister),
                    "Empty loop results caused a failed run or dropped active protection");
            empty.release();
            var changed = new org.academy.internal.common.ability.program.ProgramActionTransaction();
            changed.stage(0, runtime.guardEntities(new org.academy.api.common.ability.program.ProgramFactor.Collection(List.of(
                    new org.academy.api.common.ability.program.ProgramFactor.Entity(attacker.getUUID())))));
            helper.assertTrue(changed.commit().successful() && HealthLossGuards.hasProtection(attacker)
                            && !HealthLossGuards.hasProtection(sister),
                    "Renewal did not transfer coverage to the new selection");
            helper.assertTrue(changed.rollback().successful() && HealthLossGuards.hasProtection(sister)
                            && !HealthLossGuards.hasProtection(attacker),
                    "Rolling back a renewal did not restore its prior targets");

            var before = fixture.system.getPlayerAvailableCP(player.getUUID());
            sister.hurtServer(helper.getLevel(), damage, 6);
            helper.assertTrue(sister.getHealth() == 20 && !sister.isIncapacitated()
                            && fixture.system.getPlayerAvailableCP(player.getUUID()) < before,
                    "A covered Misaka took damage or guard failed to pay for the mob hit");
            WhiteWingActionsRuntime.close(player);
            sister.invulnerableTime = 0;
            sister.hurtServer(helper.getLevel(), damage, 100);
            helper.assertTrue(sister.isIncapacitated(), "Fixture did not down the unguarded Misaka");

            transaction = new org.academy.internal.common.ability.program.ProgramActionTransaction();
            transaction.stage(0, runtime.guardEntities(factors));
            helper.assertTrue(transaction.commit().successful(), "Guard rejected a downed Misaka target");
            transaction.release();
            WhiteWingActionsRuntime.tickGuard(player);
            helper.assertTrue(HealthLossGuards.hasProtection(sister)
                            && !org.academy.internal.common.ability.accelerator.reflection.VectorHealthLedger.hasGuard(sister),
                    "Misaka guard did not use the existing authoritative health writer");
            player.setItemInHand(hand, new net.minecraft.world.item.ItemStack(
                    org.academy.internal.common.world.item.Items.MISAKA_TOWER.get()));
            sister.interact(player, net.minecraft.world.InteractionHand.MAIN_HAND, Vec3.ZERO);
            helper.assertTrue(!sister.isIncapacitated() && sister.getHealth() == 10
                            && player.getItemInHand(hand).isEmpty(),
                    "A guarded downed Misaka did not recover from a right-click with a tower in " + hand);
            helper.assertTrue(HealthLossGuards.hasProtection(sister)
                            && !sister.rosterRecord().orElseThrow().incapacitated,
                    "Tower recovery dropped guard coverage or left the roster downed");
        } finally {
            WhiteWingActionsRuntime.close(player);
            sister.discard();
            attacker.discard();
        }
    }

    private static float actionCost(PlayerFixture fixture, WhiteWingAction action) {
        return (float) (action.cost * SkillTuning.costMultiplier(fixture.player, Skills.WHITE_WING.get())
                * fixture.system.getPlayerCalculationIntensity(fixture.player.getUUID()));
    }

    private static void assertStopped(GameTestHelper helper, PlayerFixture fixture,
                                      @Nullable LivingEntity ally, String phase) {
        var player = fixture.player;
        helper.assertTrue(fixture.system.getPlayerStatus(player.getUUID()) == AbilityData.Status.OVERLOAD,
                phase + " did not retain overload");
        helper.assertTrue(WhiteWingActionsRuntime.epoch(player) == -1 && !WhiteWingActionsRuntime.isGuarding(player),
                phase + " retained or rebuilt the action session");
        helper.assertTrue(!HealthLossGuards.hasProtection(player) && (ally == null || !HealthLossGuards.hasProtection(ally)),
                phase + " retained guard leases");
        helper.assertTrue(!player.isNoGravity(), phase + " retained the flight gravity source");
        helper.assertTrue(!player.getData(AttachmentTypes.ACTIVATED_WHITE_WING.get())
                && !Skills.WHITE_WING.get().getRuntimeData(player).orElseThrow().isEnabled(),
                phase + " retained the enabled skill or attachment");
    }

    private static final class UntrustedAccount implements AbilityResourceAccount {
        int calls;
        public double current() { calls++; return 1.0E12; }
        public double capacity() { calls++; return 1.0E12; }
        public boolean tryConsume(double amount) { calls++; return true; }
        public double recover(double amount) { calls++; return amount; }
    }

    private static final class PlayerFixture implements AutoCloseable {
        private final CapturedProgramPlayer captured;
        final ServerPlayer player;
        final AbilitySystemServer system;

        PlayerFixture(GameTestHelper helper, String name) {
            var level = helper.getLevel();
            var point = helper.absoluteVec(new Vec3(2, 3, 2));
            // This shared fixture completes NeoForge's mock configuration tracking and registers
            // the connection with the server loop, so the delayed assertions include real play ticks.
            captured = CapturedProgramPlayer.create(level, UUID.randomUUID(), name, point);
            player = captured.player();
            player.setGameMode(GameType.SURVIVAL);
            player.setNoGravity(false);
            system = AbilitySystemServer.getSystem(player);
            system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.ACCELERATOR.get());
            system.setPlayerLevel(player.getUUID(), 5);
            system.addPlayerSkill(player, Skills.WHITE_WING.get().getKeyString());
            Skills.WHITE_WING.get().getRuntimeData(player).orElseThrow().setProficiency(0);
            system.setPlayerMaxCP(player.getUUID(), 1000);
            system.setPlayerAvailableCP(player.getUUID(), 1000);
            system.setPlayerStatus(player.getUUID(), AbilityData.Status.NORMAL);
            var toggle = WhiteWing.TogglePacket.INSTANCE;
            toggle.setPacketListener(player.connection);
            WhiteWing.Server.handleToggle(toggle);
            helper.assertTrue(WhiteWing.Server.isActive(player) && player.isNoGravity(), "Real player fixture failed to activate");
        }

        @Override public void close() {
            try { WhiteWing.Server.forceDeactivate(player); }
            finally { captured.close(); }
        }
    }

    private static void verifyCase(GameTestHelper helper, AbilityConfig.SkillSettings settings, boolean succeeds) {
        var level = helper.getLevel();
        var profile = new GameProfile(UUID.randomUUID(), succeeds ? "wing-swap-ok" : "wing-swap-fail");
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        var channel = new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        var players = level.getServer().getPlayerList();
        players.placeNewPlayer(connection, player, cookie);
        player.connection.markClientLoaded();
        player.setGameMode(GameType.SURVIVAL);
        player.setNoGravity(false);
        try {
            var system = AbilitySystemServer.getSystem(player);
            var uuid = player.getUUID();
            var old = Skills.BLACK_WING.get();
            var target = Skills.WHITE_WING.get();
            system.setPlayerAbilityCategory(uuid, AbilityCategories.ACCELERATOR.get());
            system.setPlayerLevel(uuid, 5);
            system.addPlayerSkill(player, old.getKeyString());
            system.addPlayerSkill(player, target.getKeyString());
            var data = system.getPlayerData(uuid);
            var oldState = data.getSkillDataMap().get(old.getKeyString());
            var newState = data.getSkillDataMap().get(target.getKeyString());
            if (!oldState.isEnabled()) system.toggleSkill(uuid, old.getKeyString());
            if (newState.isEnabled()) system.toggleSkill(uuid, target.getKeyString());
            oldState.setProficiency(0);
            newState.setProficiency(0);
            player.setData(AttachmentTypes.ACTIVATED_BLACK_WING.get(), true);
            player.setData(AttachmentTypes.ACTIVATED_WHITE_WING.get(), false);
            float available = succeeds ? 80 : 19;
            system.setPlayerMaxCP(uuid, 60 + 7 + available);
            var occupations = data.getMutableCpOccupations();
            occupations.clear();
            var maintenance = new AbilityData.CpOccupationData(60, 0, old.getKeyString(), true);
            var timed = new AbilityData.CpOccupationData(7, 10, old.getKeyString(), false, "exchange_old_attack");
            occupations.add(maintenance);
            occupations.add(timed);
            system.setPlayerAvailableCP(uuid, available);
            system.setPlayerStatus(uuid, AbilityData.Status.NORMAL);
            // Neutralize only this case's calculation efficiency so the real new lease is exactly 80 CP.
            settings.costMultiplier = 80 / (target.getMaintenanceCost(player)
                    * system.getPlayerCalculationIntensity(uuid));
            closeTo(helper, target.getMaintenanceCost(player) * SkillTuning.costMultiplier(player, target)
                    * system.getPlayerCalculationIntensity(uuid), 80, "New lease quote must be 80 actual CP");
            helper.assertTrue(oldState.isEnabled() && !newState.isEnabled(), "Fixture must retain the learned old form");
            helper.assertTrue(occupations.size() == 2, "Fixture must install both real occupation records");
            system.getSyncManager().tick(player);
            drain(channel);

            var toggle = WhiteWing.TogglePacket.INSTANCE;
            toggle.setPacketListener(player.connection);
            WhiteWing.Server.handleToggle(toggle);
            system.getSyncManager().tick(player);
            var sync = drain(channel);

            helper.assertTrue(occupations.contains(timed) && timed.getAmount() == 7
                    && timed.getIterationTicks() == 10 && timed.getStackGroup().equals("exchange_old_attack"),
                    "Switching must retain the exact independently paid attack record");
            if (succeeds) {
                helper.assertTrue(target.isEnabled(player) && !oldState.isEnabled(), "New form did not replace the old enabled state");
                helper.assertTrue(player.getData(AttachmentTypes.ACTIVATED_WHITE_WING.get())
                        && !player.getData(AttachmentTypes.ACTIVATED_BLACK_WING.get()), "Successful switch did not update attachments");
                helper.assertTrue(occupations.size() == 2 && !occupations.contains(maintenance),
                        "Successful switch retained or duplicated the old permanent occupation");
                var permanent = occupations.stream().filter(AbilityData.CpOccupationData::isPermanent).toList();
                helper.assertTrue(permanent.size() == 1 && permanent.getFirst().getSkillId().equals(target.getKeyString()),
                        "New permanent occupation has the wrong source");
                closeTo(helper, permanent.getFirst().getAmount(), 80, "New occupation was charged more than once");
                closeTo(helper, system.getPlayerAvailableCP(uuid), 60, "Exchange must spend only the 20-CP difference");
                helper.assertTrue(data.getPersistedSkillEnabled(target.getKeyString()).orElse(false)
                        && !data.getPersistedSkillEnabled(old.getKeyString()).orElse(true), "Enabled state was not persisted");
                var cpSync = sync.cp;
                var skillSync = sync.skills;
                if (cpSync == null || skillSync == null) {
                    throw helper.assertionException(Component.literal("Exchange did not queue both CP and skill synchronization"));
                }
                closeTo(helper, cpSync.getAbilityData().getAvailableCP(), 60, "Synchronized CP disagrees with the ledger");
                helper.assertTrue(skillSync.getSkillDataMap().get(target.getKeyString()).isEnabled()
                        && !skillSync.getSkillDataMap().get(old.getKeyString()).isEnabled(), "Synchronized skill states disagree");
                helper.assertTrue(cpSync.getSkillOccupations().stream().anyMatch(snapshot ->
                        snapshot.skillId().equals(old.getKeyString()) && snapshot.occupiedCp() == 7),
                        "Synchronized CP omitted the retained attack occupation");
                verifyReverseSwitch(helper, player, timed);
            } else {
                helper.assertTrue(oldState.isEnabled() && !newState.isEnabled(), "Rejected switch changed enabled states");
                helper.assertTrue(player.getData(AttachmentTypes.ACTIVATED_BLACK_WING.get())
                        && !player.getData(AttachmentTypes.ACTIVATED_WHITE_WING.get()), "Rejected switch changed old attachments");
                helper.assertTrue(occupations.size() == 2 && occupations.getFirst() == maintenance
                        && occupations.getLast() == timed, "Rejected switch changed occupation objects or order");
                closeTo(helper, system.getPlayerAvailableCP(uuid), 19, "Rejected switch charged CP");
                helper.assertTrue(system.getPlayerStatus(uuid) == AbilityData.Status.NORMAL, "Rejected quote triggered overload");
                helper.assertTrue(sync.cp == null && sync.skills == null, "Rejected exchange emitted a CP or skill mutation sync");
            }
        } finally {
            WhiteWing.Server.forceDeactivate(player);
            BlackWing.Server.forceDeactivate(player);
            players.remove(player);
            channel.finishAndReleaseAll();
        }
    }

    private static void verifyReverseSwitch(GameTestHelper helper, ServerPlayer player, AbilityData.CpOccupationData oldAttack) {
        var system = AbilitySystemServer.getSystem(player);
        var uuid = player.getUUID();
        var white = Skills.WHITE_WING.get();
        var black = Skills.BLACK_WING.get();
        var occupations = system.getPlayerData(uuid).getMutableCpOccupations();
        var guard = WhiteWingActionsRuntime.tryAction(player, WhiteWingAction.GUARD, null, 1);
        if (guard == null) {
            throw helper.assertionException(Component.literal("Reverse-switch fixture could not start its guard"));
        }
        WhiteWingActionsRuntime.tick(player);
        helper.assertTrue(HealthLossGuards.hasProtection(player) && player.isNoGravity(),
                "Reverse-switch fixture lacks an active guard and flight source");
        long epoch = WhiteWingActionsRuntime.epoch(player);
        float before = system.getPlayerAvailableCP(uuid);
        var records = List.copyOf(occupations);
        helper.assertTrue(!system.getPlayerData(uuid).getSkillDataMap().containsKey(Skills.PLATINUM_WING.get().getKeyString()),
                "Platinum rejection fixture unexpectedly learned the hidden skill");
        var platinumToggle = PlatinumWing.TogglePacket.INSTANCE;
        platinumToggle.setPacketListener(player.connection);
        PlatinumWing.Server.handleToggle(platinumToggle);
        helper.assertTrue(WhiteWing.Server.isActive(player) && WhiteWingActionsRuntime.epoch(player) == epoch
                && WhiteWingActionsRuntime.isGuarding(player) && HealthLossGuards.hasProtection(player),
                "Rejected hidden/unlearned form discarded the white-wing session or guard");
        helper.assertTrue(player.getData(AttachmentTypes.ACTIVATED_WHITE_WING.get())
                && !player.getData(AttachmentTypes.ACTIVATED_PLATINUM_WING.get()) && player.isNoGravity(),
                "Rejected hidden/unlearned form changed attachments or gravity");
        helper.assertTrue(occupations.equals(records), "Rejected reverse switch changed exact occupation records");
        closeTo(helper, system.getPlayerAvailableCP(uuid), before, "Rejected reverse switch charged CP");

        float blackCost = black.getMaintenanceCost(player) * SkillTuning.costMultiplier(player, black)
                * system.getPlayerCalculationIntensity(uuid);
        var blackToggle = BlackWing.TogglePacket.INSTANCE;
        blackToggle.setPacketListener(player.connection);
        BlackWing.Server.handleToggle(blackToggle);
        helper.assertTrue(BlackWing.Server.isActive(player) && !white.isEnabled(player)
                && !player.getData(AttachmentTypes.ACTIVATED_WHITE_WING.get()), "Successful black-wing switch kept white enabled");
        helper.assertTrue(WhiteWingActionsRuntime.epoch(player) == -1 && !WhiteWingActionsRuntime.isGuarding(player)
                && !HealthLossGuards.hasProtection(player) && !player.isNoGravity() && !guard.tick(),
                "Successful black-wing switch retained white-wing guard, flight or action handles");
        closeTo(helper, system.getPlayerAvailableCP(uuid), before + 80 - blackCost,
                "Reverse switch did not exchange the exact maintenance delta");
        helper.assertTrue(occupations.contains(oldAttack) && oldAttack.getAmount() == 7
                && occupations.stream().noneMatch(record -> record.isPermanent() && record.getSkillId().equals(white.getKeyString())),
                "Reverse switch removed paid attacks or retained old maintenance");
        helper.assertTrue(occupations.stream().anyMatch(record -> !record.isPermanent()
                && record.getSkillId().equals(white.getKeyString())), "Reverse switch refunded its already committed guard cast");
    }

    private static void closeTo(GameTestHelper helper, float observed, float expected, String message) {
        helper.assertTrue(Math.abs(observed - expected) < EPSILON, message + " (" + observed + ")");
    }

    private static SyncSnapshot drain(EmbeddedChannel channel) {
        channel.runPendingTasks();
        SyncAbilityDataPacket cp = null;
        SyncSkillDataPacket skills = null;
        Object message;
        while ((message = channel.readOutbound()) != null) {
            try {
                if (!(message instanceof S2CPacket envelope)) continue;
                var bytes = Unpooled.buffer();
                try {
                    envelope.write(bytes);
                    int type = VarInt.read(bytes);
                    if (type == PacketTypes.SYNC_ABILITY_DATA.get().getPacketId()) cp = SyncAbilityDataPacket.CODEC.decode(bytes);
                    if (type == PacketTypes.SYNC_SKILL_DATA.get().getPacketId()) skills = SyncSkillDataPacket.CODEC.decode(bytes);
                } finally { bytes.release(); }
            } finally { ReferenceCountUtil.release(message); }
        }
        return new SyncSnapshot(cp, skills);
    }

    private record SyncSnapshot(@Nullable SyncAbilityDataPacket cp, @Nullable SyncSkillDataPacket skills) {}

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);
        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info) { super(info); }
        @Override public void run(@NonNull GameTestHelper helper) { verify(helper); }
        @Override public @NonNull MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected @NonNull MutableComponent typeDescription() { return Component.literal("Player maintenance exchange and sync"); }
    }
}
