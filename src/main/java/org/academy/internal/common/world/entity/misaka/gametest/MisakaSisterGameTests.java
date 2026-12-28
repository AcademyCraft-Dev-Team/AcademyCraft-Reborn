package org.academy.internal.common.world.entity.misaka.gametest;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.world.Container;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.gametest.framework.GameTestInstance;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.misaka.MisakaNAT;
import org.academy.api.server.ability.electromaster.ArcDischarge;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.world.entity.EntityTypes;
import org.academy.internal.common.world.entity.misaka.MisakaDayTime;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.common.world.entity.misaka.WanderStyle;
import org.academy.internal.common.world.entity.misaka.ai.MisakaCropGrazeGoal;
import org.academy.internal.common.world.entity.misaka.ai.MisakaForageFoodGoal;
import org.academy.internal.common.world.entity.misaka.perception.PerceptionService;
import org.academy.internal.common.world.entity.misaka.protection.MisakaSectionCallbackState;
import org.academy.internal.server.misaka.MisakaComputeContribution;
import org.academy.internal.server.misaka.MisakaLoadedSisterIndex;
import org.academy.internal.server.world.level.storage.MisakaSisterRoster;
import org.academy.internal.server.world.level.storage.WirelessNetworkData;
import org.academy.mixin.common.MisakaEntityLifecycleAccess;
import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class MisakaSisterGameTests {
    private static final Identifier TEST_INSTANCE_TYPE = AcademyCraft.academy("misaka_sister_function");

    private MisakaSisterGameTests() {
    }

    @SubscribeEvent
    private static void registerTestInstanceType(RegisterEvent event) {
        event.register(
                Registries.TEST_INSTANCE_TYPE,
                TEST_INSTANCE_TYPE,
                () -> MisakaSisterTestInstance.CODEC
        );
    }

    @SubscribeEvent
    public static void registerTests(RegisterGameTestsEvent event) {
        assertMskAnchors();
        register(event, "arc_occlusion", "Shared non-player discharge obeys block occlusion", MisakaSisterGameTests::runArcOcclusion);
        register(event, "spawn", "Unawakened spawn smoke", MisakaSisterGameTests::runSpawnSmoke);
        register(event, "starving", "Starving not enemy", MisakaSisterGameTests::runStarvingNotEnemy);
        register(event, "tower_awaken", "Tower awaken", MisakaSisterGameTests::runTowerAwaken);
        register(event, "waiting", "Waiting wander style", MisakaSisterGameTests::runWaitingStyle);
        register(event, "reconstruction", "Reconstruction clamp", MisakaSisterGameTests::runReconstructionClamp);
        register(event, "monster_aggro", "Monster aggro", MisakaSisterGameTests::runMonsterAggro);
        register(event, "starve_zero", "Starve at zero food", MisakaSisterGameTests::runStarveZero);
        register(event, "promax_ladder", "Promax cap ladder", MisakaSisterGameTests::runPromaxLadder);
        register(event, "daily_decay", "Daily perception decay", MisakaSisterGameTests::runDailyDecay);
        register(event, "crop_graze", "Crop graze when hungry", MisakaSisterGameTests::runCropGraze);
        register(event, "forage_food", "Forage favorite from copper chest", MisakaSisterGameTests::runForageFood);
        register(event, "unload_favor", "Roster favor without entity", MisakaSisterGameTests::runUnloadFavor);
        register(event, "bind_reject", "Bind reject reconstruction", MisakaSisterGameTests::runBindReject);
        register(event, "sleep_wake", "Sleep wakes at day", MisakaSisterGameTests::runSleepWake);
    }

    private static void register(
            RegisterGameTestsEvent event,
            String name,
            String description,
            Consumer<GameTestHelper> runner
    ) {
        var environment = event.registerEnvironment(
                AcademyCraft.academy("misaka/sister/" + name),
                name.equals("monster_aggro")
                        ? new TestEnvironmentDefinition.SetDifficulty(Difficulty.NORMAL)
                        : new TestEnvironmentDefinition.AllOf(List.of())
        );
        var data = new TestData<>(
                environment,
                Identifier.withDefaultNamespace("empty"),
                100,
                0,
                true,
                Rotation.NONE,
                false,
                1,
                1,
                false,
                32
        );
        event.registerTest(
                AcademyCraft.academy("misaka_sister_" + name),
                new MisakaSisterTestInstance(description, runner, data)
        );
    }

    static void assertMskAnchors() {
        if (Math.abs(MisakaComputeContribution.mskPerSecond(100) - 100f) > 0.001f
                || Math.abs(MisakaComputeContribution.mskPerSecond(110) - 120f) > 0.001f
                || Math.abs(MisakaComputeContribution.mskPerSecond(200) - 400f) > 0.001f) {
            throw new IllegalStateException("Misaka MSk anchors drifted from plan values");
        }
    }

    private static void runArcOcclusion(GameTestHelper helper) {
        var caster = helper.spawn(EntityTypes.MISAKA_SISTER.get(), 1, 1, 1);
        var target = helper.spawn(net.minecraft.world.entity.EntityTypes.COW, 3, 1, 1);
        caster.setNoAi(true);
        target.setNoAi(true);
        helper.setBlock(2, 1, 1, Blocks.STONE);
        helper.setBlock(2, 2, 1, Blocks.STONE);
        float health = target.getHealth();
        var skill = Skills.ARC_GENERATE.get();
        helper.assertFalse(ArcDischarge.fire(caster, target, skill, 2),
                "Discharge must not penetrate a wall");
        helper.assertTrue(target.getHealth() == health, "Occluded target keeps health");
        helper.setBlock(2, 1, 1, Blocks.AIR);
        helper.setBlock(2, 2, 1, Blocks.AIR);
        helper.assertFalse(ArcDischarge.fire(caster, caster, skill, 2),
                "Discharge must reject self damage");
        helper.assertTrue(ArcDischarge.fire(caster, target, skill, 2),
                "Visible target receives discharge from a non-player actor");
        helper.assertTrue(target.getHealth() < health, "Discharge applies server damage");
        helper.succeed();
    }

    private static void runSpawnSmoke(GameTestHelper helper) {
        var sister = helper.spawn(EntityTypes.MISAKA_SISTER.get(), 1, 1, 1);
        helper.assertFalse(sister.isAwakened(), "Rescued sister should start unawakened");
        helper.assertTrue(sister.canBeLeashed(), "Unawakened sister must be leashable");
        helper.assertTrue(sister.canBeSeenAsEnemy(), "Unawakened non-starving sister should be attackable");
        helper.assertValueEqual(20, sister.getFoodLevel(), "Unawakened food must stay frozen at full");
        helper.assertTrue(sister.getTarget() == null, "Unawakened sister must not enter combat");
        helper.succeed();
    }

    private static void runStarvingNotEnemy(GameTestHelper helper) {
        var sister = helper.spawn(EntityTypes.MISAKA_SISTER.get(), 1, 1, 1);
        helper.runAtTickTime(1L, () -> {
            var record = sister.rosterRecord().orElseThrow();
            record.awakened = true;
            record.starving = true;
            sister.bindToRecord(record);
            helper.assertTrue(sister.isStarving(), "Sister should be starving");
            helper.assertFalse(sister.canBeSeenAsEnemy(), "Starving sister must not be seen as enemy");
            helper.succeed();
        });
    }

    private static void runTowerAwaken(GameTestHelper helper) {
        var sister = helper.spawn(EntityTypes.MISAKA_SISTER.get(), 1, 1, 1);
        helper.runAtTickTime(1L, () -> {
            var server = helper.getLevel().getServer();
            var record = sister.rosterRecord().orElseThrow();
            long gameTime = helper.getLevel().getGameTime();
            PerceptionService.awakenWithTower(record, "feeder", gameTime);
            MisakaSisterRoster.get(server).modify(record.misakaUuid, sisterRecord -> {
                sisterRecord.awakened = record.awakened;
                sisterRecord.perception = record.perception;
                sisterRecord.awakeWindowEndGameTime = record.awakeWindowEndGameTime;
                sisterRecord.favorByPlayerName.putAll(record.favorByPlayerName);
            });
            sister.bindToRecord(record);
            helper.assertTrue(sister.isAwakened(), "Tower should awaken sister");
            helper.assertValueEqual(1, record.perception, "Awakened perception starts at 1");
            helper.assertValueEqual(1, record.favorByPlayerName.get("feeder"), "Feeder gains +1 favor");
            helper.assertValueEqual(
                    gameTime + PerceptionService.AWAKE_WINDOW_TICKS,
                    record.awakeWindowEndGameTime,
                    "Awake witness window should last 1000 ticks"
            );
            helper.succeed();
        });
    }

    private static void runReconstructionClamp(GameTestHelper helper) {
        var leader = helper.spawn(EntityTypes.MISAKA_SISTER.get(), 1, 1, 1);
        var follower = helper.spawn(EntityTypes.MISAKA_SISTER.get(), 3, 1, 1);
        helper.runAtTickTime(1L, () -> {
            var server = helper.getLevel().getServer();
            var roster = MisakaSisterRoster.get(server);
            var leaderRecord = leader.rosterRecord().orElseThrow();
            var followerRecord = follower.rosterRecord().orElseThrow();
            BlockPos node = helper.absolutePos(new BlockPos(2, 1, 2));
            helper.assertTrue(
                    WirelessNetworkData
                            .get(helper.getLevel()).registerNode(node, "reconstruction_node", "pw", 16, 8),
                    "Reconstruction test needs a registered network node"
            );
            roster.modify(leaderRecord.misakaUuid, rec -> {
                rec.awakened = true;
                rec.perception = 105;
                rec.highTierUnlocked = true;
                rec.networkNodePos = node;
            });
            roster.modify(followerRecord.misakaUuid, rec -> {
                rec.awakened = true;
                rec.perception = 98;
                rec.perceptionCap = PerceptionService.PROMAX_CAP;
                rec.networkNodePos = node;
            });
            leader.bindToRecord(roster.get(leaderRecord.misakaUuid).orElseThrow());
            follower.bindToRecord(roster.get(followerRecord.misakaUuid).orElseThrow());
            var clampTarget = roster.get(followerRecord.misakaUuid).orElseThrow();
            helper.assertTrue(
                    MisakaNAT.get().hasReconstructionWork(server, node, followerRecord.misakaUuid),
                    "Same-network sister above 101 should block second reconstruction"
            );
            helper.assertFalse(
                    PerceptionService.tryBreakLimit(server, clampTarget),
                    "Promax must fail while another sister holds reconstruction work"
            );
            PerceptionService.gain(server, clampTarget, 5);
            helper.assertValueEqual(100, clampTarget.perception, "Gain across 101 must clamp to 100");
            helper.succeed();
        });
    }

    private static void forceFixtureChunks(GameTestHelper helper, BlockPos maximum) {
        // The empty structure only forces its own bounding box. This fixture extends
        // past that box, and can cross into a chunk where entities do not tick.
        var forcedChunks = new ArrayList<ChunkPos>();
        helper.testInfo.addListener(new GameTestListener() {
            private void releaseChunks() {
                for (var chunk : forcedChunks) {
                    helper.getLevel().setChunkForced(chunk.x(), chunk.z(), false);
                }
                forcedChunks.clear();
            }

            @Override
            public void testStructureLoaded(@NonNull GameTestInfo testInfo) {}

            @Override
            public void testPassed(@NonNull GameTestInfo testInfo, @NonNull GameTestRunner runner) { releaseChunks(); }

            @Override
            public void testFailed(@NonNull GameTestInfo testInfo, @NonNull GameTestRunner runner) { releaseChunks(); }

            @Override
            public void testAddedForRerun(@NonNull GameTestInfo original, @NonNull GameTestInfo copy, @NonNull GameTestRunner runner) { releaseChunks(); }
        });
        var minChunk = ChunkPos.containing(helper.absolutePos(BlockPos.ZERO));
        var maxChunk = ChunkPos.containing(helper.absolutePos(maximum));
        for (int x = minChunk.x(); x <= maxChunk.x(); x++) {
            for (int z = minChunk.z(); z <= maxChunk.z(); z++) {
                if (helper.getLevel().setChunkForced(x, z, true)) forcedChunks.add(new ChunkPos(x, z));
            }
        }
    }

    private static void runMonsterAggro(GameTestHelper helper) {
        forceFixtureChunks(helper, new BlockPos(4, 0, 4));
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 5; z++) helper.setBlock(x, 0, z, Blocks.STONE);
        }
        var spawned = new Zombie[1];
        var sister = helper.spawn(EntityTypes.MISAKA_SISTER.get(), 1, 1, 1);
        helper.runAtTickTime(1L, () -> {
            var record = sister.rosterRecord().orElseThrow();
            record.awakened = true;
            record.starving = false;
            sister.bindToRecord(record);
            sister.getFoodData().setFoodLevel(10);
            sister.syncFoodLevel();
            sister.setNoAi(true);
            sister.setNoGravity(true);
            Objects.requireNonNull(sister.getAttribute(Attributes.KNOCKBACK_RESISTANCE)).setBaseValue(1);
            var zombie = helper.spawn(net.minecraft.world.entity.EntityTypes.ZOMBIE, 2, 1, 1);
            zombie.setPersistenceRequired();
            // Keep the registered production target selector. Combat/wandering and neighboring
            // fixtures must not turn this target-acquisition check into a survival test.
            zombie.goalSelector.removeAllGoals(goal -> true);
            Objects.requireNonNull(zombie.getAttribute(Attributes.FOLLOW_RANGE)).setBaseValue(4);
            zombie.setNoGravity(true);
            zombie.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.NETHERITE_HELMET));
            // MisakaSisterTargetGoal intentionally samples a random interval in production.
            zombie.getRandom().setSeed(0L);
            spawned[0] = zombie;
        });
        helper.succeedWhen(() -> {
            var zombie = spawned[0];
            if (zombie == null) throw helper.assertionException(Component.literal("Zombie must survive fixture: absent"));
            helper.assertTrue(!zombie.isRemoved(), "Zombie must survive fixture: "
                    + zombie.getRemovalReason() + " at " + zombie.position()
                    + " sister=" + sister.position() + " difficulty=" + helper.getLevel().getDifficulty());
            helper.assertTrue(sister.getHealth() == sister.getMaxHealth()
                            && !sister.isStarving() && !sister.isIncapacitated() && sister.canBeSeenAsEnemy(),
                    "Target fixture must remain healthy and attackable: hp=" + sister.getHealth()
                            + " starving=" + sister.isStarving() + " downed=" + sister.isIncapacitated());
            helper.assertTrue(zombie.getTarget() == sister,
                    "Production target selector has not acquired this sister: actual=" + zombie.getTarget()
                            + " zombie=" + zombie.position() + " sister=" + sister.position()
                            + " visible=" + zombie.hasLineOfSight(sister)
                            + " zombieTicks=" + zombie.tickCount + " sisterTicks=" + sister.tickCount
                            + " noAi=" + zombie.isNoAi()
                            + " ticking=" + helper.getLevel().isPositionEntityTicking(zombie.blockPosition())
                            + " candidates=" + helper.getLevel().getEntitiesOfClass(
                                    MisakaSisterEntity.class,
                                    zombie.getBoundingBox().inflate(4)).contains(sister)
                            + " combat=" + TargetingConditions.forCombat()
                                    .range(4).test(helper.getLevel(), zombie, sister)
                            + " section=" + (((MisakaEntityLifecycleAccess) sister)
                                    .academy$getLifecycleCallback() instanceof
                                    MisakaSectionCallbackState state
                                    ? state.academy$currentSection().getStatus() : "absent")
                            + " goals=" + zombie.targetSelector.getAvailableGoals().stream()
                                    .map(goal -> goal.getGoal().getClass().getSimpleName() + ":" + goal.isRunning()).toList());
        });
    }

    private static void runStarveZero(GameTestHelper helper) {
        var sister = helper.spawn(EntityTypes.MISAKA_SISTER.get(), 1, 1, 1);
        helper.runAtTickTime(1L, () -> {
            var record = sister.rosterRecord().orElseThrow();
            record.awakened = true;
            sister.bindToRecord(record);
            sister.getFoodData().setFoodLevel(0);
            sister.syncFoodLevel();
        });
        helper.runAtTickTime(5L, () -> {
            helper.assertTrue(sister.isStarving(), "Sister should be starving at food level 0");
            helper.assertFalse(sister.canBeSeenAsEnemy(), "Starving sister must not be seen as enemy");
            float acceptedHealth = sister.getHealth();
            sister.setHealth(0.5f);
            helper.assertTrue(sister.getHealth() == acceptedHealth, "Untrusted setHealth must restore accepted health");
            helper.assertFalse(sister.isIncapacitated(), "A rejected health write must not incapacitate");
        });
        helper.runAtTickTime(10L, () -> {
            helper.assertTrue(sister.getHealth() >= 1.0f, "Starving sister HP must stay at least 1");
            var record = sister.rosterRecord().orElseThrow();
            helper.assertTrue(record.starving, "Roster starving flag should sync from entity");
            helper.succeed();
        });
    }

    private static void runPromaxLadder(GameTestHelper helper) {
        var sister = helper.spawn(EntityTypes.MISAKA_SISTER.get(), 1, 1, 1);
        helper.runAtTickTime(1L, () -> {
            var server = helper.getLevel().getServer();
            var record = sister.rosterRecord().orElseThrow();
            record.awakened = true;
            record.perception = 90;
            sister.bindToRecord(record);
            helper.assertTrue(PerceptionService.tryBreakLimit(server, record), "Promax should break base cap");
            helper.assertValueEqual(PerceptionService.PROMAX_CAP, record.perceptionCap, "Cap should rise to 110");
            helper.assertValueEqual(100, record.perception, "Promax grants +10 perception");
            PerceptionService.gain(server, record, 5);
            helper.assertTrue(record.highTierUnlocked, "Crossing 101 unlocks high tier");
            helper.assertValueEqual(PerceptionService.HIGH_TIER_CAP, record.perceptionCap, "Cap should rise to 200");
            helper.succeed();
        });
    }

    private static void runWaitingStyle(GameTestHelper helper) {
        var sister = helper.spawn(EntityTypes.MISAKA_SISTER.get(), 1, 1, 1);
        helper.runAtTickTime(1L, () -> {
            var record = sister.rosterRecord().orElseThrow();
            record.awakened = true;
            record.wanderStyle = WanderStyle.WAITING;
            sister.bindToRecord(record);
            sister.setWanderStyle(WanderStyle.WAITING);
            helper.assertValueEqual(
                    WanderStyle.WAITING.ordinal(),
                    sister.getWanderStyle().ordinal(),
                    "Waiting style should sync to entity"
            );
            var followGoal = sister.followGoal();
            var wanderGoal = sister.networkWanderGoal();
            helper.assertFalse(followGoal != null && followGoal.canUse(), "Follow must not run while waiting");
            helper.assertFalse(wanderGoal != null && wanderGoal.canUse(), "Wander must not run while waiting");
            helper.succeed();
        });
    }

    private static void runDailyDecay(GameTestHelper helper) {
        var sister = helper.spawn(EntityTypes.MISAKA_SISTER.get(), 1, 1, 1);
        helper.runAtTickTime(1L, () -> {
            var record = sister.rosterRecord().orElseThrow();
            record.awakened = true;
            record.perception = 100;
            record.highTierUnlocked = false;
            record.favorByPlayerName.put("friend", 5);
            record.favorByPlayerName.put("stranger", -1);
            PerceptionService.applyDailyDecay(record, "stranger"::equals);
            helper.assertValueEqual(100, record.perception, "Offline friend should prevent daily loss");
            PerceptionService.applyDailyDecay(record, "friend"::equals);
            helper.assertValueEqual(94, record.perception, "p=100 daily loss should be 1+5=6");

            record.perception = 105;
            record.highTierUnlocked = true;
            PerceptionService.applyDailyDecay(record, "friend"::equals);
            helper.assertTrue(record.perception >= 101, "highTierUnlocked floor must stay at 101");
            helper.assertValueEqual(101, record.perception, "105 with loss 6 floors at 101");

            record.perception = 40;
            record.highTierUnlocked = false;
            record.promaxUsed = true;
            PerceptionService.applyDailyDecay(record, "friend"::equals);
            helper.assertValueEqual(37, record.perception, "promax without high tier must not use 101 floor");
            helper.succeed();
        });
    }

    private static void runCropGraze(GameTestHelper helper) {
        helper.setBlock(1, 0, 1, Blocks.FARMLAND);
        helper.setBlock(1, 1, 1, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, CropBlock.MAX_AGE));
        var sister = helper.spawn(EntityTypes.MISAKA_SISTER.get(), 1, 2, 1);
        helper.runAtTickTime(1L, () -> {
            var record = sister.rosterRecord().orElseThrow();
            record.awakened = true;
            sister.bindToRecord(record);
            sister.getFoodData().setFoodLevel(5);
            sister.syncFoodLevel();
            var cropPos = helper.absolutePos(new BlockPos(1, 1, 1));
            sister.snapTo(cropPos.getX() + 0.5, cropPos.getY() + 1.0, cropPos.getZ() + 0.5, 0.0f, 0.0f);
            var goal = new MisakaCropGrazeGoal(sister);
            helper.assertTrue(goal.canUse(), "Hungry sister with no container food should graze");
            goal.start();
            goal.tick();
            helper.assertValueEqual(
                    0,
                    helper.getBlockState(new BlockPos(1, 1, 1)).getValue(CropBlock.AGE),
                    "Mature crop should reset to age 0 after graze"
            );
            helper.assertTrue(sister.getFoodLevel() >= 9, "Crop graze should restore 4 food");
            helper.succeed();
        });
    }

    private static void runForageFood(GameTestHelper helper) {
        helper.setBlock(2, 1, 1, Blocks.COPPER_CHEST.weathering().unaffected());
        var sister = helper.spawn(EntityTypes.MISAKA_SISTER.get(), 1, 1, 1);
        helper.runAtTickTime(1L, () -> {
            var chestPos = helper.absolutePos(new BlockPos(2, 1, 1));
            var be = helper.getLevel().getBlockEntity(chestPos);
            if (!(be instanceof Container container)) {
                throw helper.assertionException(Component.literal("Copper chest must be a container"));
            }
            container.setItem(0, new ItemStack(Items.COOKED_BEEF));
            var record = sister.rosterRecord().orElseThrow();
            record.awakened = true;
            sister.bindToRecord(record);
            sister.getFoodData().setFoodLevel(8);
            sister.syncFoodLevel();
            sister.snapTo(chestPos.getX() + 0.5, chestPos.getY(), chestPos.getZ() + 0.5, 0.0f, 0.0f);
            var goal = new MisakaForageFoodGoal(sister);
            helper.assertTrue(goal.canUse(), "Hungry sister should forage copper chest food");
            goal.start();
            for (int i = 0; i < 5; i++) {
                goal.tick();
            }
            helper.assertTrue(sister.getFoodLevel() > 8, "Foraging should raise food level");
            helper.assertTrue(container.getItem(0).isEmpty(), "Chest food should be consumed");
            helper.succeed();
        });
    }

    private static void runUnloadFavor(GameTestHelper helper) {
        var roster = MisakaSisterRoster.get(helper.getLevel().getServer());
        // Construct the offline roster fixture directly; discard is deliberately not an unload API.
        var record = roster.tryRegisterRescued(helper.getLevel().getRandom(),
                MisakaDayTime.dayIndex(helper.getLevel())).orElseThrow();
        record.awakened = true;
        roster.modify(record.misakaUuid, rec -> rec.favorByPlayerName.put("offline", 7));
        var stored = roster.get(record.misakaUuid).orElseThrow();
        helper.assertTrue(MisakaLoadedSisterIndex.getByMisakaUuid(record.misakaUuid) == null,
                "Offline fixture has no loaded instance");
        helper.assertValueEqual(7, stored.favorByPlayerName.get("offline"), "Roster favor must update without loaded entity");
        helper.succeed();
    }

    private static void runBindReject(GameTestHelper helper) {
        var leader = helper.spawn(EntityTypes.MISAKA_SISTER.get(), 1, 1, 1);
        var follower = helper.spawn(EntityTypes.MISAKA_SISTER.get(), 3, 1, 1);
        helper.runAtTickTime(1L, () -> {
            var server = helper.getLevel().getServer();
            var roster = MisakaSisterRoster.get(server);
            var leaderRecord = leader.rosterRecord().orElseThrow();
            var followerRecord = follower.rosterRecord().orElseThrow();
            BlockPos node = helper.absolutePos(new BlockPos(2, 1, 2));
            helper.assertTrue(
                    WirelessNetworkData
                            .get(helper.getLevel())
                            .registerNode(node, "misaka_test_node", "pw", 16, 8),
                    "Test wireless node must register"
            );
            roster.modify(leaderRecord.misakaUuid, rec -> {
                rec.awakened = true;
                rec.perception = 105;
                rec.highTierUnlocked = true;
                rec.networkNodePos = node;
            });
            roster.modify(followerRecord.misakaUuid, rec -> {
                rec.awakened = true;
                rec.perception = 110;
                rec.perceptionCap = PerceptionService.HIGH_TIER_CAP;
                rec.highTierUnlocked = true;
                rec.networkNodePos = null;
            });
            helper.assertFalse(
                    MisakaNAT.get().bindSisterToNode(helper.getLevel(), followerRecord.misakaUuid, node),
                    "Bind must reject second reconstruction work on same network"
            );
            helper.assertTrue(
                    roster.get(followerRecord.misakaUuid).orElseThrow().networkNodePos == null,
                    "Rejected bind must leave networkNodePos null"
            );
            helper.succeed();
        });
    }

    private static void runSleepWake(GameTestHelper helper) {
        forceFixtureChunks(helper, new BlockPos(1, 0, 1));
        var sister = helper.spawn(EntityTypes.MISAKA_SISTER.get(), 1, 1, 1);
        helper.setBlock(1, 1, 1, Blocks.BED.red());
        helper.runAtTickTime(1L, () -> {
            var record = sister.rosterRecord().orElseThrow();
            record.awakened = true;
            sister.bindToRecord(record);
            var bed = helper.absolutePos(new BlockPos(1, 1, 1));
            sister.startSleeping(bed);
            helper.assertTrue(sister.isSleeping(), "Sister should start sleeping");
            helper.assertFalse(sister.isEffectiveAi(), "No navigation or combat while asleep");
            var atRest = sister.position();
            sister.setDeltaMovement(1, 0, 0);
            sister.travel(new Vec3(1, 0, 0));
            helper.assertTrue(sister.position().equals(atRest) && sister.getDeltaMovement().lengthSqr() == 0,
                    "Travel cannot move a sleeping sister");
            sister.setWanderStyle(WanderStyle.WAITING);
        });
        helper.runAtTickTime(3L, () -> {
            helper.assertFalse(sister.isSleeping(), "WAITING style should wake sleeping sister");
            helper.assertTrue(
                    sister.getPose() != Pose.SLEEPING,
                    "Waking must clear SLEEPING pose or she stays sideways"
            );
            helper.succeed();
        });
    }

    private static final class MisakaSisterTestInstance extends GameTestInstance {
        private static final MapCodec<MisakaSisterTestInstance> CODEC = RecordCodecBuilder.mapCodec(instance ->
                instance.group(TestData.CODEC.forGetter(MisakaSisterTestInstance::info))
                        .apply(instance, data -> new MisakaSisterTestInstance(
                                "Misaka sister",
                                MisakaSisterGameTests::runSpawnSmoke,
                                data
                        ))
        );

        private final String description;
        private final Consumer<GameTestHelper> runner;

        private MisakaSisterTestInstance(
                String description,
                Consumer<GameTestHelper> runner,
                TestData<Holder<TestEnvironmentDefinition<?>>> info
        ) {
            super(info);
            this.description = description;
            this.runner = runner;
        }

        @Override
        public void run(@NonNull GameTestHelper helper) {
            runner.accept(helper);
        }

        @Override
        public @NonNull MapCodec<? extends GameTestInstance> codec() {
            return CODEC;
        }

        @Override
        protected @NonNull MutableComponent typeDescription() {
            return Component.literal(description);
        }
    }
}
