package org.academy.addon.common.mentalout.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.addon.common.mentalout.control.*;
import org.academy.addon.common.mentalout.targeting.MentaloutTargeting;
import org.academy.addon.registry.AddonAbilityCategories;
import org.academy.addon.registry.AddonAttachmentTypes;
import org.academy.addon.registry.AddonSkills;
import org.academy.api.common.ability.program.ProgramActionTransaction;
import org.academy.api.common.entitycontrol.*;
import org.academy.api.common.gametest.GameTestData;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.academy.AcademyServices.ABILITIES;
import static org.academy.AcademyServices.ABILITY_TESTS;
import static org.academy.AcademyServices.COMBAT;

@EventBusSubscriber
public final class MentaloutGameTests {
    private static final Identifier TEST_INSTANCE_TYPE = AcademyCraft.academy("mentalout_function");
    private static final Identifier SOURCE = AcademyCraft.academy("gametest_mental_control");
    private static final Identifier PERCEPTION_SOURCE = AcademyCraft.academy("gametest_mental_perception");
    private static final Identifier IMPRESSION_GUARD_SOURCE = AcademyCraft.academy("impression_guard_target");
    private static final AtomicInteger NEXT_CONTROLLER_ID = new AtomicInteger();

    private MentaloutGameTests() {
    }

    @SubscribeEvent
    private static void registerTestInstanceType(RegisterEvent event) {
        event.register(
                Registries.TEST_INSTANCE_TYPE,
                TEST_INSTANCE_TYPE,
                () -> MentaloutTestInstance.CODEC
        );
    }

    @SubscribeEvent
    private static void registerTests(RegisterGameTestsEvent event) {
        for (var scenario : Scenario.values()) {
            var environment = event.registerEnvironment(AcademyCraft.academy("mentalout/" + scenario.serializedName));
            var data = GameTestData.of(
                    environment,
                    Identifier.withDefaultNamespace("empty"),
                    scenario.maxTicks,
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
                    AcademyCraft.academy("mentalout_" + scenario.serializedName),
                    new MentaloutTestInstance(scenario, data)
            );
        }
    }

    private static ControlHandle forceTarget(
            ServerPlayer controller,
            LivingEntity subject,
            LivingEntity target,
            long duration
    ) {
        return MentalControlApi.apply(new ControlRequest(
                controller,
                subject,
                SOURCE,
                100,
                subject.level().getGameTime() + duration,
                List.of(new ControlDirective.ForceTarget(target.getUUID()))
        ));
    }

    private static ControlHandle forceTargetPermanently(
            ServerPlayer controller,
            LivingEntity subject,
            LivingEntity target
    ) {
        return MentalControlApi.apply(ControlRequest.permanent(
                controller,
                subject,
                SOURCE,
                100,
                new ControlDirective.ForceTarget(target.getUUID())
        ));
    }

    private static ControlHandle freeze(ServerPlayer controller, LivingEntity subject) {
        return MentalControlApi.apply(new ControlRequest(
                controller,
                subject,
                SOURCE,
                100,
                subject.level().getGameTime() + 8L,
                List.of(new ControlDirective.FreezeAi())
        ));
    }

    private static ControlHandle impression(ServerPlayer controller, LivingEntity subject) {
        return MentalControlApi.apply(ControlRequest.permanent(
                controller,
                subject,
                SOURCE,
                100,
                new ControlDirective.ImpressionAlliance()
        ));
    }

    private static ControlHandle moveTo(
            ServerPlayer controller,
            LivingEntity subject,
            Vec3 destination
    ) {
        return MentalControlApi.apply(ControlRequest.permanent(
                controller,
                subject,
                SOURCE,
                100,
                new ControlDirective.MoveTo(new ControlDestination.Position(
                        subject.level().dimension().identifier(),
                        destination
                ))
        ));
    }

    private static ControlHandle impressionGuardTarget(
            ServerPlayer controller,
            LivingEntity subject,
            LivingEntity target
    ) {
        return MentalControlApi.apply(new ControlRequest(
                controller,
                subject,
                IMPRESSION_GUARD_SOURCE,
                Integer.MIN_VALUE,
                subject.level().getGameTime() + 40L,
                List.of(new ControlDirective.ForceTarget(target.getUUID()))
        ));
    }

    private static ServerPlayer createController(GameTestHelper helper) {
        return createController(helper, GameType.CREATIVE);
    }

    private static ServerPlayer createController(GameTestHelper helper, GameType mode) {
        var profile = new GameProfile(
                UUID.randomUUID(),
                "ac-test-" + NEXT_CONTROLLER_ID.incrementAndGet()
        );
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(
                helper.getLevel().getServer(),
                helper.getLevel(),
                profile,
                cookie.clientInformation()
        );
        var position = helper.absoluteVec(Vec3.atBottomCenterOf(
                new BlockPos(1, 2, 1)
        ));
        var connection = new Connection(PacketFlow.SERVERBOUND) {
            @Override
            public boolean isMemoryConnection() {
                return true;
            }
        };
        GameTestData.connect(connection);
        COMBAT.runInternalCorrection(player, () -> player.snapTo(position.x, position.y, position.z, 0.0F, 0.0F));
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        onFinish(helper, () -> {
            var players = helper.getLevel().getServer().getPlayerList();
            if (players.getPlayer(player.getUUID()) == player) players.remove(player);
        });
        player.connection.markClientLoaded();
        helper.assertTrue(player.position().distanceToSqr(position) < 1.0e-6,
                "Controller must join in the test arena");
        player.setGameMode(GameType.SURVIVAL);
        if (mode != GameType.SURVIVAL) player.setGameMode(mode);
        return player;
    }

    private static void finish(
            GameTestHelper helper,
            ServerPlayer controller,
            ControlHandle handle
    ) {
        handle.close();
        helper.getLevel().getServer().getPlayerList().remove(controller);
        helper.succeed();
    }

    private static void rideUpward(GameTestHelper helper, ServerPlayer controller) {
        controller.setYRot(0.0f);
        controller.setXRot(-30.0f);
        helper.assertTrue(controller.getXRot() == -30, "Pitch rejected");
        controller.setLastClientInput(new Input(true, false, false, false, false, false, true));
    }

    private static void prepareArena(GameTestHelper helper) {
        for (var x = -2; x <= 16; x++) {
            for (var z = -2; z <= 4; z++) {
                helper.setBlock(x, 1, z, Blocks.STONE);
            }
        }
    }

    static void closeOnFinish(GameTestHelper helper, ControlHandle handle) {
        onFinish(helper, handle::close);
    }

    static void closeOnFinish(GameTestHelper helper, MentalPerceptionRuntime.Handle handle) {
        onFinish(helper, handle::close);
    }

    private static void onFinish(GameTestHelper helper, Runnable cleanup) {
        helper.testInfo.addListener(new GameTestListener() {
            @Override
            public void testStructureLoaded(GameTestInfo info) {
            }

            @Override
            public void testPassed(GameTestInfo info, GameTestRunner runner) {
                cleanup.run();
            }

            @Override
            public void testFailed(GameTestInfo info, GameTestRunner runner) {
                cleanup.run();
            }

            @Override
            public void testAddedForRerun(GameTestInfo original, GameTestInfo copy, GameTestRunner runner) {
                cleanup.run();
            }
        });
    }

    private static void loadArena(GameTestHelper helper) {
        var forced = new ArrayList<ChunkPos>();
        var level = helper.getLevel();
        onFinish(helper, () -> {
            for (var chunk : forced) level.setChunkForced(chunk.x(), chunk.z(), false);
            forced.clear();
        });
        var min = ChunkPos.containing(helper.absolutePos(new BlockPos(-2, 0, -2)));
        var max = ChunkPos.containing(helper.absolutePos(new BlockPos(16, 0, 16)));
        for (var x = min.x(); x <= max.x(); x++) {
            for (var z = min.z(); z <= max.z(); z++) {
                var chunk = new ChunkPos(x, z);
                if (GameTestData.forceTickingChunk(level, chunk)) forced.add(chunk);
            }
        }
    }

    private enum Scenario {
        EMPOWERMENT_SPONSORSHIP("empowerment_sponsorship", 40) {
            @Override
            void run(GameTestHelper helper) {
                var owner = createController(helper, GameType.SURVIVAL);
                var target = createController(helper, GameType.SURVIVAL);
                for (var player : List.of(owner, target)) {
                    ABILITY_TESTS.initialize(helper, player, AddonAbilityCategories.MENTALOUT.get(), 5, 400);
                }
                try {
                    var system = ABILITIES.system(owner);
                    var skill = AddonSkills.WIDE_AREA_INTERFERENCE.get();
                    var marker = AddonAttachmentTypes.COORDINATED_TARGET.get();
                    var targetId = target.getUUID();
                    var before = system.getPlayerAvailableCP(owner.getUUID());
                    system.setPlayerAvailableCP(targetId, 5);
                    helper.assertTrue(MentaloutEmpowermentRuntime.startCoordinated(owner, target)
                                    && owner.getExistingData(marker).orElse(-1) == target.getId(),
                            "Coordinated player must have a visible marker");
                    helper.assertTrue(!system.castCpIfActionSucceeds(target, skill, 28, () -> false)
                                    && system.getPlayerAvailableCP(owner.getUUID()) == before
                                    && system.getPlayerAvailableCP(targetId) == 5,
                            "A cancelled cast must not consume either player's CP");
                    helper.assertTrue(system.tryTimedOccupation(targetId, 28, skill, 20)
                                    && system.getPlayerAvailableCP(owner.getUUID()) == before - 23
                                    && system.getPlayerAvailableCP(targetId) == 0,
                            "Only the missing CP must be occupied on the coordinator");
                    MentaloutEmpowermentRuntime.stop(owner);
                    helper.assertTrue(!owner.hasData(marker), "Stopping coordination must remove the marker");
                } finally {
                    MentaloutEmpowermentRuntime.stop(owner);
                }
                helper.succeed();
            }
        },
        EMPOWERMENT_ROLLBACK("empowerment_rollback", 40) {
            @Override
            void run(GameTestHelper helper) {
                var controller = createController(helper);
                var other = createController(helper);
                var original = helper.spawn(EntityTypes.ZOMBIE, 2, 2, 1);
                var replacement = helper.spawn(EntityTypes.ZOMBIE, 4, 2, 1);
                try {
                    helper.assertTrue(MentaloutEmpowermentRuntime.startCoordinated(controller, original)
                                    && MentaloutEmpowermentRuntime.startCoordinated(other, replacement),
                            "Both initial links must be active");
                    var originalAttack = original.getAttributeValue(Attributes.ATTACK_DAMAGE);
                    var replacementAttack = replacement.getAttributeValue(Attributes.ATTACK_DAMAGE);
                    controller.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 200, 0));

                    var transaction = new ProgramActionTransaction();
                    transaction.stage(1, MentaloutEmpowermentRuntime.coordinatedAction(controller, replacement));
                    transaction.stage(2, MentaloutEmpowermentRuntime.wideAreaAction(controller, List.of(controller)));
                    var result = transaction.commit();
                    helper.assertTrue(!result.successful() && result.nodeId() == 2 && result.rollbackFailures() == 0,
                            "A self-only roster must fail at the second action and roll back the first");
                    helper.assertTrue(original.getUUID().equals(MentaloutEmpowermentRuntime.coordinatedTargetOf(controller))
                                    && replacement.getUUID().equals(MentaloutEmpowermentRuntime.coordinatedTargetOf(other)),
                            "Rollback must restore both controllers' links");
                    helper.assertTrue(original.getAttributeValue(Attributes.ATTACK_DAMAGE) == originalAttack
                                    && replacement.getAttributeValue(Attributes.ATTACK_DAMAGE) == replacementAttack,
                            "Rollback must restore both attack modifiers");
                    helper.assertTrue(!replacement.hasEffect(MobEffects.NIGHT_VISION),
                            "A failed action sequence must not publish mirrored effects");

                    var retry = new ProgramActionTransaction();
                    retry.stage(1, MentaloutEmpowermentRuntime.coordinatedAction(controller, replacement));
                    helper.assertTrue(retry.commit().successful() && !replacement.hasEffect(MobEffects.NIGHT_VISION),
                            "Mirrored effects must wait for release");
                    retry.release();
                    helper.assertTrue(replacement.hasEffect(MobEffects.NIGHT_VISION),
                            "Release must publish the new controller's effects");
                } finally {
                    MentaloutEmpowermentRuntime.stop(controller);
                    MentaloutEmpowermentRuntime.stop(other);
                }
                helper.succeed();
            }
        },
        WORK_ENDURANCE("work_endurance", 72500) {
            @Override
            void run(GameTestHelper helper) {
                var controller = createController(helper);
                var workers = new ArrayList<LivingEntity>();
                for (var x = 0; x < 10; x++) for (var z = 0; z < 10; z++) helper.setBlock(x, 1, z, Blocks.STONE);
                for (var i = 0; i < 64; i++) {
                    var worker = helper.spawn(EntityTypes.VILLAGER, i % 8 + 1, 2, i / 8 + 1);
                    workers.add(worker);
                }
                var region = new BlockWorkRegion(helper.getLevel().dimension().identifier(),
                        helper.absolutePos(new BlockPos(0, 2, 0)), helper.absolutePos(new BlockPos(9, 2, 9)));
                var result = GroupControlApi.dispatch(new GroupControlRequest(controller, SOURCE, workers,
                        new GroupControlCommand.Work(region, WorkSettings.defaults()), 1000));
                helper.assertValueEqual(result.applied(), 64, "All workers accepted");
                helper.runAtTickTime(72000, () -> {
                    for (var worker : workers)
                        helper.assertTrue(MentalControlApi.hasAiTakeover(worker),
                                "Worker lost control within one simulated hour: " + worker.getUUID());
                    GroupControlApi.cancelWork(helper.getLevel().getServer(), controller.getUUID(),
                            workers.stream().map(LivingEntity::getUUID).collect(Collectors.toSet()));
                    helper.getLevel().getServer().getPlayerList().remove(controller);
                    helper.succeed();
                });
            }
        },
        WORK_PLANTING("work_planting", 100) {
            @Override
            void run(GameTestHelper helper) {
                prepareArena(helper);
                var controller = createController(helper);
                var worker = helper.spawn(EntityTypes.VILLAGER, 2, 2, 1);
                var cropPos = helper.absolutePos(new BlockPos(3, 2, 1));
                var supplyPos = helper.absolutePos(new BlockPos(1, 2, 2));
                helper.setBlock(3, 1, 1, Blocks.DIRT);
                helper.setBlock(1, 2, 2, Blocks.CHEST);
                var chest = (Container) Objects.requireNonNull(helper.getLevel().getBlockEntity(supplyPos));
                chest.setItem(0, new ItemStack(Items.WHEAT_SEEDS, 16));
                var settings = new WorkSettings(WorkSettings.Mode.FARMING, true, false, true, false,
                        List.of("minecraft:wheat"), Optional.of(supplyPos), Optional.empty());
                var region = new BlockWorkRegion(helper.getLevel().dimension().identifier(), cropPos.below(), cropPos);
                GroupControlApi.dispatch(new GroupControlRequest(controller, SOURCE, List.of(worker),
                        new GroupControlCommand.Work(region, settings), 1000));
                var subjects = Set.of(worker.getUUID());
                helper.startSequence().thenExecuteAfter(60, () -> {
                    helper.assertTrue(helper.getLevel().getBlockState(cropPos).is(Blocks.WHEAT), "Worker did not plant supplied seed");
                    GroupControlRuntime.cancelWork(helper.getLevel().getServer(), controller.getUUID(), subjects);
                }).thenWaitUntil(() -> {
                    var orders = WorkOrderData.get(helper.getLevel().getServer());
                    helper.assertTrue(orders.selected(controller.getUUID(), subjects).isEmpty(),
                            "Cancelled planting order still holds cargo");
                }).thenExecute(() -> {
                    var remaining = chest.countItem(Items.WHEAT_SEEDS)
                            + controller.getInventory().countItem(Items.WHEAT_SEEDS);
                    helper.assertValueEqual(remaining, 15, "Planting must consume exactly one seed");
                    helper.assertTrue(worker.getMainHandItem().isEmpty(), "Virtual tools must not occupy equipment slots");
                    helper.getLevel().getServer().getPlayerList().remove(controller);
                }).thenSucceed();
            }
        },
        WORK_MINING("work_mining", 100) {
            @Override
            void run(GameTestHelper helper) {
                prepareArena(helper);
                var controller = createController(helper);
                var worker = helper.spawn(EntityTypes.VILLAGER, 2, 2, 1);
                var block = helper.absolutePos(new BlockPos(3, 2, 1));
                helper.setBlock(3, 2, 1, Blocks.STONE);
                var region = new BlockWorkRegion(helper.getLevel().dimension().identifier(), block, block);
                var settings = new WorkSettings(WorkSettings.Mode.MINING, false, true, false, false,
                        List.of("minecraft:stone"), Optional.empty(), Optional.empty());
                GroupControlApi.dispatch(new GroupControlRequest(controller, SOURCE, List.of(worker),
                        new GroupControlCommand.Work(region, settings), 1000));
                helper.runAtTickTime(70, () -> {
                    helper.assertTrue(helper.getLevel().getBlockState(block).isAir(), "Worker did not mine stone");
                    helper.assertValueEqual(controller.getInventory().countItem(Items.COBBLESTONE),
                            1, "Mining must produce one item, without duplication");
                    helper.assertFalse(MentalControlApi.hasAiTakeover(worker), "Completed one-shot work retained AI lease");
                    helper.assertTrue(worker.getMainHandItem().isEmpty(), "Virtual tools must not occupy equipment slots");
                    helper.getLevel().getServer().getPlayerList().remove(controller);
                    helper.succeed();
                });
            }
        },
        WORK_EXCAVATION("work_excavation", 1600) {
            @Override
            void run(GameTestHelper helper) {
                prepareArena(helper);
                var controller = createController(helper);
                var worker = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
                var min = helper.absolutePos(new BlockPos(4, 2, 1));
                var max = helper.absolutePos(new BlockPos(7, 8, 4));
                for (var block : BlockPos.betweenClosed(min, max))
                    helper.getLevel().setBlock(block, Blocks.DIRT.defaultBlockState(), 3);
                var region = new BlockWorkRegion(helper.getLevel().dimension().identifier(), min, max);
                var settings = new WorkSettings(WorkSettings.Mode.MINING, false, true, false, false,
                        List.of("minecraft:dirt"), Optional.empty(), Optional.empty());
                GroupControlApi.dispatch(new GroupControlRequest(controller, SOURCE, List.of(worker),
                        new GroupControlCommand.Work(region, settings), 1000));
                helper.runAtTickTime(1450, () -> {
                    for (var block : BlockPos.betweenClosed(min, max))
                        helper.assertTrue(helper.getLevel().getBlockState(block).isAir(),
                                "Excavation left a block at " + block);
                    helper.assertValueEqual(controller.getInventory().countItem(Items.DIRT), 112,
                            "All excavation drops must be delivered exactly once");
                    helper.assertFalse(MentalControlApi.hasAiTakeover(worker), "Finished excavation retained control");
                    helper.getLevel().getServer().getPlayerList().remove(controller);
                    helper.succeed();
                });
            }
        },
        WORK_MASS_EXCAVATION("work_mass_excavation", 1100) {
            @Override
            void run(GameTestHelper helper) {
                var controller = createController(helper);
                for (var x = 0; x <= 28; x++) for (var z = 0; z <= 18; z++) helper.setBlock(x, 1, z, Blocks.STONE);
                var workers = new ArrayList<LivingEntity>();
                for (var i = 0; i < 64; i++) {
                    int row = i / 8 + 1;
                    LivingEntity worker = i < 4 ? helper.spawn(EntityTypes.RAVAGER, i % 8 + 1, 2, row)
                            : helper.spawn(EntityTypes.CREEPER, i % 8 + 1, 2, row);
                    workers.add(worker);
                }
                var min = helper.absolutePos(new BlockPos(11, 2, 1));
                var max = min.offset(15, 15, 15);
                for (var block : BlockPos.betweenClosed(min, max))
                    helper.getLevel().setBlock(block, Blocks.DIRT.defaultBlockState(), 3);
                var marker = min.west();
                helper.getLevel().setBlock(marker, Blocks.DIRT.defaultBlockState(), 3);
                var region = new BlockWorkRegion(helper.getLevel().dimension().identifier(), min, max);
                var settings = new WorkSettings(WorkSettings.Mode.MINING, false, true, false, false,
                        List.of("minecraft:dirt"), Optional.empty(), Optional.empty(), WorkSettings.MiningReach.AREA);
                var result = GroupControlApi.dispatch(new GroupControlRequest(controller, SOURCE, workers,
                        new GroupControlCommand.Work(region, settings), 1000));
                helper.assertValueEqual(result.applied(), 64, "All workers must accept area excavation");
                helper.succeedWhen(() -> {
                    for (var block : BlockPos.betweenClosed(min, max))
                        helper.assertTrue(helper.getLevel().getBlockState(block).isAir(),
                                "Maximum-size excavation left a block at " + block);
                    var spilled = helper.getLevel().getEntitiesOfClass(ItemEntity.class,
                                    controller.getBoundingBox().inflate(10), entity -> entity.getItem().is(Items.DIRT))
                            .stream().mapToInt(entity -> entity.getItem().getCount()).sum();
                    helper.assertValueEqual(controller.getInventory().countItem(Items.DIRT) + spilled,
                            4096, "Shared targets and drops must be processed exactly once");
                    helper.assertTrue(helper.getLevel().getBlockState(marker).is(Blocks.DIRT), "Area work escaped the selected bounds");
                    for (var worker : workers)
                        helper.assertFalse(MentalControlApi.hasAiTakeover(worker), "Finished group retained AI lease");
                    helper.getLevel().getServer().getPlayerList().remove(controller);
                });
            }
        },
        WORK_REACH_POLICY("work_reach_policy", 250) {
            @Override
            void run(GameTestHelper helper) {
                prepareArena(helper);
                var controller = createController(helper);
                var worker = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
                var block = helper.absolutePos(new BlockPos(3, 12, 1));
                helper.getLevel().setBlock(block, Blocks.STONE.defaultBlockState(), 3);
                var region = new BlockWorkRegion(helper.getLevel().dimension().identifier(), block, block);
                var nearby = new WorkSettings(WorkSettings.Mode.MINING, false, true, false, false,
                        List.of(), Optional.empty(), Optional.empty(), WorkSettings.MiningReach.NEARBY);
                GroupControlApi.dispatch(new GroupControlRequest(controller, SOURCE, List.of(worker),
                        new GroupControlCommand.Work(region, nearby), 1000));
                helper.runAtTickTime(80, () -> {
                    helper.assertTrue(helper.getLevel().getBlockState(block).is(Blocks.STONE), "Nearby mode ignored the reach limit");
                    helper.assertTrue(MentalControlApi.hasAiTakeover(worker), "Unreachable nearby task falsely completed");
                    var area = new WorkSettings(WorkSettings.Mode.MINING, false, true, false, false,
                            List.of(), Optional.empty(), Optional.empty(), WorkSettings.MiningReach.AREA);
                    GroupControlApi.dispatch(new GroupControlRequest(controller, SOURCE, List.of(worker),
                            new GroupControlCommand.Work(region, area), 1000));
                });
                helper.runAtTickTime(180, () -> {
                    helper.assertTrue(helper.getLevel().getBlockState(block).isAir(), "Area mode failed to clear inaccessible block");
                    helper.assertFalse(MentalControlApi.hasAiTakeover(worker), "Completed area task retained control");
                    helper.getLevel().getServer().getPlayerList().remove(controller);
                    helper.succeed();
                });
            }
        },
        WORK_BLOCKED_TARGET("work_blocked_target", 160) {
            @Override
            void run(GameTestHelper helper) {
                prepareArena(helper);
                var controller = createController(helper);
                var worker = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
                var low = helper.absolutePos(new BlockPos(3, 2, 1));
                var high = low.above();
                helper.getLevel().setBlock(low, Blocks.DIRT.defaultBlockState(), 3);
                helper.getLevel().setBlock(high, Blocks.OBSIDIAN.defaultBlockState(), 3);
                var region = new BlockWorkRegion(helper.getLevel().dimension().identifier(), low, high);
                var settings = new WorkSettings(WorkSettings.Mode.MINING, false, true, false, false,
                        List.of(), Optional.empty(), Optional.empty(), WorkSettings.MiningReach.AREA);
                GroupControlApi.dispatch(new GroupControlRequest(controller, SOURCE, List.of(worker),
                        new GroupControlCommand.Work(region, settings), 1000));
                helper.runAtTickTime(100, () -> {
                    helper.assertTrue(helper.getLevel().getBlockState(low).isAir(), "Blocked upper target starved mineable dirt");
                    helper.assertTrue(helper.getLevel().getBlockState(high).is(Blocks.OBSIDIAN), "Iron fallback exceeded its tier");
                    helper.assertTrue(MentalControlApi.hasAiTakeover(worker), "Blocked one-shot work falsely completed");
                    GroupControlApi.cancelWork(helper.getLevel().getServer(), controller.getUUID(), Set.of(worker.getUUID()));
                    helper.getLevel().getServer().getPlayerList().remove(controller);
                    helper.succeed();
                });
            }
        },
        WORK_DEFAULT_EQUIPMENT("work_default_equipment", 100) {
            @Override
            void run(GameTestHelper helper) {
                prepareArena(helper);
                var controller = createController(helper);
                var worker = helper.spawn(EntityTypes.ZOMBIE, 2, 2, 1);
                for (var slot : EquipmentSlot.values()) worker.setItemSlot(slot, ItemStack.EMPTY);
                var armor = Objects.requireNonNull(worker.getAttribute(Attributes.ARMOR));
                var attack = Objects.requireNonNull(worker.getAttribute(Attributes.ATTACK_DAMAGE));
                var armorBefore = armor.getValue();
                var attackBefore = attack.getValue();
                var cell = helper.absolutePos(new BlockPos(3, 2, 1));
                var region = new BlockWorkRegion(helper.getLevel().dimension().identifier(), cell, cell);
                GroupControlApi.dispatch(new GroupControlRequest(controller, SOURCE, List.of(worker),
                        new GroupControlCommand.Work(region, WorkSettings.defaults()), 1000));
                helper.runAtTickTime(10, () -> {
                    helper.assertValueEqual(armor.getValue(), armorBefore + 15, "Empty armor slots need iron protection");
                    helper.assertValueEqual(attack.getValue(), attackBefore + 5, "Empty hand needs iron sword bonus");
                    helper.assertFalse(ControlledEquipment.miningTool(worker, Blocks.OBSIDIAN.defaultBlockState())
                            .isCorrectToolForDrops(Blocks.OBSIDIAN.defaultBlockState()), "Fallback must retain iron harvest limits");
                    worker.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
                    worker.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_PICKAXE));
                });
                helper.runAtTickTime(25, () -> {
                    var armorModifier = armor.getModifier(Identifier.fromNamespaceAndPath("academy", "control_default_armor"));
                    if (armorModifier == null)
                        throw helper.assertionException(Component.literal("Missing virtual armor modifier"));
                    helper.assertValueEqual(armorModifier.amount(),
                            9.0, "An occupied armor slot must not receive virtual armor");
                    helper.assertTrue(attack.getModifier(Identifier.fromNamespaceAndPath("academy", "control_default_weapon")) == null,
                            "Real equipment must replace the virtual weapon bonus");
                    var real = worker.getMainHandItem();
                    helper.assertTrue(ControlledEquipment.miningTool(worker, Blocks.STONE.defaultBlockState()) == real,
                            "Real tool and its enchantments must take precedence");
                    ControlledEquipment.damageRealTool(worker, real, 1);
                    helper.assertValueEqual(real.getDamageValue(), 1, "Real tools still consume durability");
                    GroupControlApi.cancelWork(helper.getLevel().getServer(), controller.getUUID(), Set.of(worker.getUUID()));
                    helper.assertTrue(armor.getModifier(Identifier.fromNamespaceAndPath("academy", "control_default_armor")) == null,
                            "Cancelling control must remove default armor");
                    helper.assertTrue(worker.getItemBySlot(EquipmentSlot.HEAD).isEmpty(), "Virtual armor must not create items");
                    helper.assertTrue(helper.getLevel().getBlockState(cell).isAir(), "No supplied seed must mean no planting");
                    helper.getLevel().getServer().getPlayerList().remove(controller);
                    helper.succeed();
                });
            }
        },
        WORK_SHEARING("work_shearing", 100) {
            @Override
            void run(GameTestHelper helper) {
                prepareArena(helper);
                var controller = createController(helper);
                var worker = helper.spawn(EntityTypes.VILLAGER, 2, 2, 1);
                var sheep = helper.spawn(EntityTypes.SHEEP, 3, 2, 1);
                sheep.setNoAi(true);
                var region = new BlockWorkRegion(helper.getLevel().dimension().identifier(),
                        helper.absolutePos(new BlockPos(1, 2, 0)), helper.absolutePos(new BlockPos(4, 3, 2)));
                var settings = new WorkSettings(WorkSettings.Mode.SHEARING, false, true, false, false,
                        List.of("minecraft:sheep"), Optional.empty(), Optional.empty());
                GroupControlApi.dispatch(new GroupControlRequest(controller, SOURCE, List.of(worker),
                        new GroupControlCommand.Work(region, settings), 1000));
                helper.runAtTickTime(50, () -> {
                    helper.assertTrue(sheep.isSheared(), "Empty-handed worker must shear with virtual shears");
                    helper.assertTrue(worker.getMainHandItem().isEmpty(), "Virtual shears must not generate equipment");
                    helper.assertFalse(MentalControlApi.hasAiTakeover(worker), "One-shot shearing must finish");
                    helper.getLevel().getServer().getPlayerList().remove(controller);
                    helper.succeed();
                });
            }
        },
        PERSISTENT_WORK("persistent_work", 180) {
            @Override
            void run(GameTestHelper helper) {
                prepareArena(helper);
                var controller = createController(helper);
                var worker = helper.spawn(EntityTypes.VILLAGER, 3, 2, 1);
                MentalControlMemory.remember(controller, worker);
                var region = new BlockWorkRegion(helper.getLevel().dimension().identifier(),
                        helper.absolutePos(new BlockPos(2, 2, 1)), helper.absolutePos(new BlockPos(4, 2, 1)));
                var result = GroupControlApi.dispatch(new GroupControlRequest(controller, SOURCE, List.of(worker),
                        new GroupControlCommand.Work(region, WorkSettings.defaults()), 1000));
                helper.assertValueEqual(result.applied(), 1, "Work order accepted");
                helper.runAtTickTime(30, () -> {
                    helper.assertTrue(MentalControlApi.hasAiTakeover(worker), "Idle work lost AI ownership");
                    GroupControlRuntime.setWorkPaused(
                            helper.getLevel().getServer(), controller.getUUID(), Set.of(worker.getUUID()), true);
                });
                helper.runAtTickTime(45, () -> {
                    helper.assertTrue(MentalControlApi.hasAiTakeover(worker), "Paused work released autonomous AI");
                    var data = WorkOrderData.get(helper.getLevel().getServer());
                    var ops = helper.getLevel().registryAccess().createSerializationContext(JsonOps.INSTANCE);
                    var codec = WorkOrderData.CODEC;
                    var saved = codec.encodeStart(ops, data).getOrThrow();
                    var loaded = codec.parse(ops, saved).getOrThrow();
                    helper.assertValueEqual(loaded.entries().size(), data.entries().size(), "Saved order codec lost entries");
                    loaded.entries().forEach(data::put);
                    GroupControlRuntime.clear();
                });
                helper.runAtTickTime(85, () -> {
                    helper.assertTrue(MentalControlApi.hasAiTakeover(worker), "Saved work did not reconstruct AI ownership");
                    GroupControlRuntime.setWorkPaused(
                            helper.getLevel().getServer(), controller.getUUID(), Set.of(worker.getUUID()), false);
                });
                helper.runAtTickTime(140, () -> {
                    helper.assertTrue(MentalControlApi.hasAiTakeover(worker), "Resumed work lost AI ownership");
                    GroupControlRuntime.cancelWork(
                            helper.getLevel().getServer(), controller.getUUID(), Set.of(worker.getUUID()));
                    helper.assertFalse(MentalControlApi.hasAiTakeover(worker), "Cancelled work retained AI ownership");
                    helper.getLevel().getServer().getPlayerList().remove(controller);
                    helper.succeed();
                });
            }
        },
        MOB_FORCE_TARGET("mob_force_target", 70) {
            @Override
            void run(GameTestHelper helper) {
                var controller = createController(helper);
                var zombie = helper.spawn(EntityTypes.ZOMBIE, 1, 2, 1);
                var cow = helper.spawn(EntityTypes.COW, 3, 2, 1);
                zombie.setPersistenceRequired();
                zombie.setNoAi(true);
                cow.setPersistenceRequired();
                cow.setNoAi(true);
                var initialHealth = cow.getHealth();
                var handle = forceTarget(controller, zombie, cow, 60L);
                closeOnFinish(helper, handle);

                helper.runAtTickTime(2L, () -> {
                    helper.assertTrue(
                            MentalControlRuntime.getForcedTarget(zombie) == cow,
                            "Zombie lost the effective forced target"
                    );
                    helper.assertTrue(zombie.getTarget() == cow, "Zombie did not adopt the forced target");
                    helper.assertTrue(zombie.isAggressive(),
                            "Generic forced-combat executor did not activate immediately");
                });
                helper.runAtTickTime(50L, () -> {
                    helper.assertTrue(cow.getHealth() < initialHealth,
                            "Generic forced-combat executor did not damage its target with native AI disabled");
                    finish(helper, controller, handle);
                });
            }
        },
        PLAYER_FREEZE_AND_RELATION("player_freeze_and_relation", 40) {
            @Override
            void run(GameTestHelper helper) {
                var controller = createController(helper);
                var subject = createController(helper);
                var subjectPosition = helper.absoluteVec(Vec3.atBottomCenterOf(
                        new BlockPos(4, 2, 1)
                ));
                subject.snapTo(subjectPosition.x, subjectPosition.y, subjectPosition.z, 0.0f, 0.0f);
                var freeze = freeze(controller, subject);
                closeOnFinish(helper, freeze);
                var relation = impression(controller, subject);
                closeOnFinish(helper, relation);

                helper.runAtTickTime(3L, () -> {
                    helper.assertTrue(MentalControlRuntime.isFrozen(subject),
                            "Player adapter did not expose an effective freeze lease");
                    helper.assertValueEqual(
                            MentalControlApi.allianceDecision(subject, controller),
                            AttackDecision.DENY,
                            "Player impression alliance decision"
                    );
                });
                helper.runAtTickTime(12L, () -> {
                    helper.assertTrue(freeze.isClosed(), "Player freeze did not expire");
                    helper.assertFalse(MentalControlRuntime.isFrozen(subject),
                            "Player remained frozen after lease expiry");
                    relation.close();
                    helper.getLevel().getServer().getPlayerList().remove(subject);
                    finish(helper, controller, freeze);
                });
            }
        },
        IMPRESSION_RIDING_FLIGHT("impression_riding_flight", 45) {
            @Override
            void run(GameTestHelper helper) {
                var controller = createController(helper, GameType.SURVIVAL);
                var allay = helper.spawn(EntityTypes.ALLAY, 3, 2, 1);
                allay.setPersistenceRequired();
                var relation = impression(controller, allay);
                closeOnFinish(helper, relation);
                var initialPosition = allay.position();
                var result = ImpressionRidingManager.requestMount(controller, allay);
                helper.assertValueEqual(
                        result,
                        ImpressionRidingManager.MountResult.PENDING,
                        "Impression riding request"
                );

                helper.runAtTickTime(3L, () -> {
                    helper.assertTrue(controller.getVehicle() == allay,
                            "Controller did not mount the impression target after releasing Shift");
                    rideUpward(helper, controller);
                });
                helper.runAtTickTime(25L, () -> {
                    helper.assertTrue(allay.position().distanceToSqr(initialPosition) > 1.0,
                            "Rider input did not move the impression target: initial="
                                    + initialPosition + ", current=" + allay.position()
                                    + ", velocity=" + allay.getDeltaMovement()
                                    + ", vehicle=" + controller.getVehicle()
                                    + ", direct=" + MentalControlApi.inspect(
                                    allay, ControlCapability.DIRECT_CONTROL).orElse(null));
                    helper.assertTrue(allay.getY() > initialPosition.y + 0.25,
                            "Flying impression target did not follow upward rider view input: initial="
                                    + initialPosition + ", current=" + allay.position()
                                    + ", velocity=" + allay.getDeltaMovement() + ", pitch=" + controller.getXRot()
                                    + ", targetY=" + allay.getMoveControl().getWantedY());
                    relation.close();
                });
                helper.runAtTickTime(30L, () -> {
                    helper.assertFalse(controller.isPassenger(),
                            "Rider remained mounted after impression control ended");
                    helper.assertTrue(MentalControlApi.inspect(
                                    allay, ControlCapability.DIRECT_CONTROL).isEmpty(),
                            "Riding direct-control lease survived impression release");
                    finish(helper, controller, relation);
                });
            }
        },
        IMPRESSION_RIDING_PLAYER("impression_riding_player", 45) {
            @Override
            void run(GameTestHelper helper) {
                var controller = createController(helper, GameType.SURVIVAL);
                var subject = createController(helper, GameType.SURVIVAL);
                Objects.requireNonNull(subject.getAttribute(NeoForgeMod.CREATIVE_FLIGHT)).setBaseValue(1.0);
                var subjectPosition = helper.absoluteVec(Vec3.atBottomCenterOf(
                        new BlockPos(4, 2, 1)
                ));
                subject.snapTo(
                        subjectPosition.x,
                        subjectPosition.y,
                        subjectPosition.z,
                        0.0f,
                        0.0f
                );
                subject.getAbilities().flying = true;
                subject.onUpdateAbilities();
                var relation = impression(controller, subject);
                closeOnFinish(helper, relation);
                var initialPosition = subject.position();
                var result = ImpressionRidingManager.requestMount(controller, subject);
                helper.assertValueEqual(
                        result,
                        ImpressionRidingManager.MountResult.PENDING,
                        "Player impression riding request"
                );

                helper.runAtTickTime(3L, () -> {
                    helper.assertTrue(controller.getVehicle() == subject,
                            "Controller did not mount the impressed player");
                    rideUpward(helper, controller);
                });
                helper.runAtTickTime(25L, () -> {
                    helper.assertTrue(subject.position().distanceToSqr(initialPosition) > 1.0,
                            "Rider input did not move the impressed player: initial=" + initialPosition
                                    + ", current=" + subject.position() + ", velocity=" + subject.getDeltaMovement()
                                    + ", pitch=" + controller.getXRot() + ", flying=" + subject.getAbilities().flying
                                    + ", mounted=" + (controller.getVehicle() == subject));
                    helper.assertTrue(subject.getY() > initialPosition.y + 0.25,
                            "Rider input did not control the impressed player's flight");
                    helper.assertTrue(
                            ImpressionRidingManager.blocksUntrustedWorldAction(subject),
                            "Impressed player's own actions were not blocked while ridden"
                    );
                    relation.close();
                });
                helper.runAtTickTime(30L, () -> {
                    helper.assertFalse(controller.isPassenger(),
                            "Controller remained mounted after player impression ended");
                    helper.assertTrue(MentalControlApi.inspect(
                                    subject, ControlCapability.DIRECT_CONTROL).isEmpty(),
                            "Player riding direct-control lease survived impression release");
                    helper.getLevel().getServer().getPlayerList().remove(subject);
                    finish(helper, controller, relation);
                });
            }
        },
        PLAYER_PATH_SERVER_FALLBACK("player_path_server_fallback", 55) {
            @Override
            void run(GameTestHelper helper) {
                var controller = createController(helper);
                var subject = createController(helper, GameType.SURVIVAL);
                var subjectPosition = helper.absoluteVec(Vec3.atBottomCenterOf(
                        new BlockPos(3, 2, 1)
                ));
                subject.snapTo(subjectPosition.x, subjectPosition.y, subjectPosition.z, 0.0f, 0.0f);
                helper.assertTrue(subject.position().distanceToSqr(subjectPosition) < 1.0e-6,
                        "Server path must start at the requested position");
                var destination = helper.absoluteVec(Vec3.atBottomCenterOf(
                        new BlockPos(8, 2, 1)
                ));
                var initialDistanceSqr = subject.position().distanceToSqr(destination);
                var handle = MentalControlApi.apply(ControlRequest.permanent(
                        controller,
                        subject,
                        SOURCE,
                        250,
                        new ControlDirective.MoveTo(new ControlDestination.Position(
                                helper.getLevel().dimension().identifier(), destination))
                ));
                closeOnFinish(helper, handle);
                helper.runAtTickTime(32L, () -> {
                    helper.assertTrue(handle.failureReason().isEmpty(),
                            "Server-authoritative player path failed without client Ready: "
                                    + handle.failureReason().orElse(null));
                    helper.assertTrue(subject.position().distanceToSqr(destination)
                                    < initialDistanceSqr,
                            "Unconfirmed player client did not use server-authoritative movement");
                    helper.getLevel().getServer().getPlayerList().remove(subject);
                    finish(helper, controller, handle);
                });
            }
        },
        MOB_PERMANENT_TARGET_LIFECYCLE("mob_permanent_target_lifecycle", 220) {
            @Override
            void run(GameTestHelper helper) {
                var controller = createController(helper);
                var zombie = helper.spawn(EntityTypes.ZOMBIE, 1, 2, 1);
                var cow = helper.spawn(EntityTypes.COW, 3, 2, 1);
                zombie.setPersistenceRequired();
                cow.setPersistenceRequired();
                cow.setPermanentlyInvulnerable(true);
                var handle = forceTargetPermanently(controller, zombie, cow);
                closeOnFinish(helper, handle);

                helper.runAtTickTime(170L, () -> {
                    helper.assertFalse(handle.isClosed(), "Permanent target lease expired without explicit release");
                    helper.assertTrue(
                            MentalControlRuntime.getForcedTarget(zombie) == cow,
                            "Permanent forced target was not maintained"
                    );
                    cow.setPermanentlyInvulnerable(false);
                    cow.kill(helper.getLevel());
                });
                helper.runAtTickTime(175L, () -> {
                    helper.assertTrue(handle.isClosed(), "Target death did not release permanent target lease");
                    helper.assertTrue(
                            MentalControlRuntime.getForcedTarget(zombie) == null,
                            "Dead forced target remained effective"
                    );
                    helper.getLevel().getServer().getPlayerList().remove(controller);
                    helper.succeed();
                });
            }
        },
        SIGHT_DESTINATION_ENTITY_AND_BLOCK("sight_destination_entity_and_block", 30) {
            @Override
            void run(GameTestHelper helper) {
                var controller = createController(helper, GameType.SURVIVAL);
                var target = helper.spawn(EntityTypes.ZOMBIE, 1, 2, 3);
                target.setPersistenceRequired();
                target.setBaby(false);
                controller.snapTo(controller.position(), 0.0f, 0.0f);

                helper.runAtTickTime(2L, () -> {
                    var entityHit = MentaloutTargeting.findSightDestination(
                            controller, MentaloutTargeting.MAX_SIGHT_RANGE);
                    helper.assertTrue(
                            entityHit instanceof ControlDestination.Entity(var uuid)
                                    && uuid.equals(target.getUUID()),
                            "Sight destination did not select the looked-at entity"
                    );

                    var moved = helper.absoluteVec(Vec3.atBottomCenterOf(
                            new BlockPos(12, 2, 3)
                    ));
                    target.snapTo(moved.x, moved.y, moved.z, 0.0f, 0.0f);
                    helper.setBlock(1, 3, 4, Blocks.STONE);
                });
                helper.runAtTickTime(4L, () -> {
                    var blockHit = MentaloutTargeting.findSightDestination(
                            controller, MentaloutTargeting.MAX_SIGHT_RANGE);
                    var expected = helper.absoluteVec(Vec3.atBottomCenterOf(
                            new BlockPos(1, 3, 3)
                    ));
                    helper.assertTrue(
                            blockHit instanceof ControlDestination.Position(var dimension, var value)
                                    && dimension.equals(helper.getLevel().dimension().identifier())
                                    && value.distanceToSqr(expected) < 1.0e-6,
                            "Sight destination did not return the outside face position"
                    );
                    helper.getLevel().getServer().getPlayerList().remove(controller);
                    helper.succeed();
                });
            }
        },
        PATH_POSITION_COMPLETES_IN_RADIUS("path_position_completes_in_radius", 160) {
            @Override
            void run(GameTestHelper helper) {
                var controller = createController(helper);
                var zombie = helper.spawn(EntityTypes.ZOMBIE, 2, 2, 1);
                zombie.setPersistenceRequired();
                var destination = helper.absoluteVec(Vec3.atBottomCenterOf(
                        new BlockPos(4, 2, 1)
                ));
                var handle = MentalControlApi.apply(ControlRequest.permanent(
                        controller,
                        zombie,
                        SOURCE,
                        100,
                        new ControlDirective.MoveTo(new ControlDestination.Position(
                                helper.getLevel().dimension().identifier(),
                                destination
                        ))
                ));
                closeOnFinish(helper, handle);
                var closestDistanceSqr = new double[]{zombie.position().distanceToSqr(destination)};
                helper.onEachTick(() -> closestDistanceSqr[0] = Math.min(
                        closestDistanceSqr[0], zombie.position().distanceToSqr(destination)));

                helper.runAtTickTime(3L, () -> {
                    helper.assertFalse(handle.isClosed(), "Move-to lease completed outside the one-block radius");
                    helper.assertTrue(
                            zombie.position().distanceToSqr(destination) > 1.0,
                            "Controlled mob began inside the one-block arrival radius"
                    );
                });
                helper.runAtTickTime(80L, () -> {
                    helper.assertTrue(handle.isClosed(), "Move-to lease did not complete after navigation");
                    helper.assertTrue(
                            closestDistanceSqr[0] <= 1.0,
                            "Controlled mob never entered the one-block arrival radius: closestDistanceSqr="
                                    + closestDistanceSqr[0]
                    );
                    finish(helper, controller, handle);
                });
            }
        },
        PATH_CONTROL_REJECTS_VANILLA_TARGET_AND_ROUTE("path_control_rejects_vanilla_target_and_route", 180) {
            @Override
            void run(GameTestHelper helper) {
                var controller = createController(helper);
                var zombie = helper.spawn(EntityTypes.ZOMBIE, 4, 2, 1);
                var villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
                zombie.setPersistenceRequired();
                villager.setPersistenceRequired();
                villager.setNoAi(true);
                zombie.setTarget(villager);
                zombie.getNavigation().moveTo(villager, 1.0);

                var destination = helper.absoluteVec(Vec3.atBottomCenterOf(
                        new BlockPos(10, 2, 1)
                ));
                var handle = MentalControlApi.apply(ControlRequest.permanent(
                        controller,
                        zombie,
                        SOURCE,
                        100,
                        new ControlDirective.MoveTo(new ControlDestination.Position(
                                helper.getLevel().dimension().identifier(),
                                destination
                        ))
                ));
                closeOnFinish(helper, handle);
                var minimumXWhileControlled = new double[]{zombie.getX()};
                var closestDistanceSqr = new double[]{zombie.position().distanceToSqr(destination)};
                helper.onEachTick(() -> {
                    if (handle.isClosed()) return;
                    minimumXWhileControlled[0] = Math.min(minimumXWhileControlled[0], zombie.getX());
                    closestDistanceSqr[0] = Math.min(
                            closestDistanceSqr[0], zombie.position().distanceToSqr(destination));
                });

                helper.runAtTickTime(10L, () -> {
                    helper.assertTrue(zombie.getTarget() == null,
                            "Path control retained the vanilla villager target");
                    helper.assertTrue(!zombie.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET),
                            "Path control retained a vanilla ATTACK_TARGET memory");
                });
                helper.runAtTickTime(150L, () -> {
                    helper.assertTrue(handle.isClosed(),
                            "Exclusive mental route did not complete: distanceSqr="
                                    + zombie.position().distanceToSqr(destination)
                                    + ", failure=" + handle.failureReason().orElse(null));
                    helper.assertTrue(handle.failureReason().isEmpty(),
                            "Exclusive mental route failed: " + handle.failureReason().orElse(null));
                    helper.assertTrue(closestDistanceSqr[0] <= 1.0,
                            "Zombie never reached the mental destination before the lease completed");
                    helper.assertTrue(minimumXWhileControlled[0]
                                    >= helper.absolutePos(new BlockPos(3, 2, 1)).getX(),
                            "Zombie moved back toward its vanilla target during mental navigation");
                    finish(helper, controller, handle);
                });
            }
        },
        CUBE_MOB_PATH_AND_CUBE_DAMAGE("cube_mob_path_and_cube_damage", 180) {
            @Override
            void run(GameTestHelper helper) {
                var controller = createController(helper);
                var attacker = helper.spawn(EntityTypes.SLIME, 2, 2, 1);
                var victim = helper.spawn(EntityTypes.SLIME, 3, 2, 3);
                attacker.setSize(2, true);
                victim.setSize(2, true);
                attacker.setPersistenceRequired();
                victim.setPersistenceRequired();
                victim.setNoAi(true);
                var destination = helper.absoluteVec(Vec3.atBottomCenterOf(
                        new BlockPos(6, 2, 1)
                ));
                var pathHandle = MentalControlApi.apply(ControlRequest.permanent(
                        controller,
                        attacker,
                        SOURCE,
                        100,
                        new ControlDirective.MoveTo(new ControlDestination.Position(
                                helper.getLevel().dimension().identifier(),
                                destination
                        ))
                ));
                closeOnFinish(helper, pathHandle);
                var closestDistanceSqr = new double[]{attacker.position().distanceToSqr(destination)};
                helper.onEachTick(() -> closestDistanceSqr[0] = Math.min(
                        closestDistanceSqr[0], attacker.position().distanceToSqr(destination)));

                helper.runAtTickTime(3L, () -> helper.assertTrue(
                        attacker.getMoveControl() instanceof CubeMobMoveControlAccess,
                        "Cube move control bridge was not applied"
                ));

                helper.runAtTickTime(170L, () -> {
                    helper.assertTrue(pathHandle.isClosed(),
                            "Slime move-to lease did not complete: distanceSqr="
                                    + attacker.position().distanceToSqr(destination)
                                    + ", failure=" + pathHandle.failureReason().orElse(null));
                    helper.assertTrue(pathHandle.failureReason().isEmpty(),
                            "Slime movement ended abnormally: distanceSqr="
                                    + attacker.position().distanceToSqr(destination)
                                    + ", failure=" + pathHandle.failureReason().orElse(null));
                    helper.assertTrue(closestDistanceSqr[0] <= 1.0,
                            "Slime never entered the one-block arrival radius: closestDistanceSqr="
                                    + closestDistanceSqr[0]);

                    var targetHandle = forceTargetPermanently(controller, attacker, victim);
                    closeOnFinish(helper, targetHandle);
                    victim.snapTo(
                            attacker.getX() + 0.25,
                            attacker.getY(),
                            attacker.getZ(),
                            victim.getYRot(),
                            victim.getXRot()
                    );
                    var oldHealth = victim.getHealth();
                    attacker.push(victim);
                    helper.assertTrue(
                            victim.getHealth() < oldHealth,
                            "Controlled slime could not damage another slime on contact"
                    );
                    targetHandle.close();
                    finish(helper, controller, pathHandle);
                });
            }
        },
        PATH_UNREACHABLE_REPORTS_FAILURE("path_unreachable_reports_failure", 80) {
            @Override
            void run(GameTestHelper helper) {
                var controller = createController(helper);
                var zombie = helper.spawn(EntityTypes.ZOMBIE, 6, 2, 1);
                zombie.setPersistenceRequired();
                for (var x = 9; x <= 11; x++) {
                    for (var z = 0; z <= 2; z++) {
                        if (x == 10 && z == 1) continue;
                        for (var y = 1; y <= 5; y++) {
                            helper.setBlock(x, y, z, Blocks.STONE);
                        }
                    }
                }
                helper.setBlock(10, 2, 1, Blocks.STONE);
                helper.setBlock(10, 5, 1, Blocks.STONE);
                var destination = helper.absoluteVec(Vec3.atBottomCenterOf(
                        new BlockPos(10, 2, 1)
                ));
                var handle = MentalControlApi.apply(ControlRequest.permanent(
                        controller,
                        zombie,
                        SOURCE,
                        100,
                        new ControlDirective.MoveTo(new ControlDestination.Position(
                                helper.getLevel().dimension().identifier(),
                                destination
                        ))
                ));
                closeOnFinish(helper, handle);

                helper.runAtTickTime(3L, () ->
                        helper.assertFalse(handle.isClosed(), "Unreachable path failed before three attempts"));
                helper.runAtTickTime(45L, () -> {
                    var path = zombie.getNavigation().getPath();
                    helper.assertTrue(handle.isClosed(), "Unreachable path remained active after three attempts; "
                            + "canOccupy=" + helper.getLevel().noCollision(zombie,
                            zombie.getBoundingBox().move(destination.subtract(zombie.position())))
                            + ", path=" + path + ", canReach="
                            + (path == null ? null : path.canReach()));
                    helper.assertValueEqual(
                            handle.failureReason(),
                            Optional.of(ControlFailureReason.UNREACHABLE_DESTINATION),
                            "Unreachable path failure reason"
                    );
                    finish(helper, controller, handle);
                });
            }
        },
        GUARD_REACTIVE_TARGET_AND_RETURN("guard_reactive_target_and_return", 80) {
            @Override
            void run(GameTestHelper helper) {
                var controller = createController(helper);
                controller.setPermanentlyInvulnerable(true);
                var guardian = helper.spawn(EntityTypes.ZOMBIE, 3, 2, 1);
                var threat = helper.spawn(EntityTypes.SKELETON, 6, 2, 1);
                guardian.setPersistenceRequired();
                threat.setPersistenceRequired();
                threat.setPermanentlyInvulnerable(true);
                var threatHandle = forceTarget(controller, threat, controller, 40L);
                closeOnFinish(helper, threatHandle);
                var handle = MentalControlApi.apply(ControlRequest.permanent(
                        controller,
                        guardian,
                        SOURCE,
                        100,
                        new ControlDirective.Guard(new ControlDestination.Entity(controller.getUUID()))
                ));
                closeOnFinish(helper, handle);

                helper.runAtTickTime(10L, () -> {
                    helper.assertFalse(handle.isClosed(), "Guard lease closed before threat selection");
                    helper.assertTrue(
                            MentalControlRuntime.effectiveDirective(guardian, ControlCapability.GUARD_CONTROL)
                                    .orElse(null) instanceof ControlDirective.Guard,
                            "Guard directive was not effective"
                    );
                    helper.assertTrue(
                            MentalControlRuntime.getForcedTarget(threat) == controller,
                            "Threat did not retain its forced controller target"
                    );
                    helper.assertTrue(
                            MentalControlRuntime.getGuardTarget(guardian) == threat,
                            "Guard binding did not retain the selected threat"
                    );
                    helper.assertTrue(guardian.getTarget() == threat, "Guard did not select the active threat");
                    helper.assertValueEqual(
                            MentalControlApi.attackDecision(guardian, controller),
                            AttackDecision.DENY,
                            "Guard protection decision"
                    );
                    threat.setPermanentlyInvulnerable(false);
                    threat.kill(helper.getLevel());
                    threatHandle.close();
                });
                helper.runAtTickTime(60L, () -> {
                    helper.assertTrue(
                            guardian.getTarget() != controller,
                            "Guard attacked its controller while returning to the anchor"
                    );
                    helper.assertTrue(
                            guardian.position().distanceToSqr(controller.position()) <= 1.0,
                            "Guard did not stop within the one-block dynamic anchor radius: distanceSqr="
                                    + guardian.position().distanceToSqr(controller.position())
                    );
                    finish(helper, controller, handle);
                });
            }
        },
        MOB_FREEZE_RECOVERY("mob_freeze_recovery", 50) {
            @Override
            void run(GameTestHelper helper) {
                var controller = createController(helper);
                var zombie = helper.spawn(EntityTypes.ZOMBIE, 3, 2, 1);
                var villager = helper.spawn(EntityTypes.VILLAGER, 8, 2, 1);
                zombie.setPersistenceRequired();
                zombie.setBaby(false);
                zombie.setOnGround(true);
                zombie.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
                villager.setPersistenceRequired();
                villager.setNoAi(true);
                var handle = freeze(controller, zombie);
                closeOnFinish(helper, handle);
                var recoveryStart = new double[2];

                helper.runAtTickTime(3L, () -> {
                    helper.assertTrue(MentalControlRuntime.isFrozen(zombie), "Zombie freeze ended too early");
                    helper.assertTrue(zombie.getNavigation().isDone(), "Frozen zombie retained a path");
                    helper.assertTrue(!zombie.isNoAi(), "Freeze must not persist through the vanilla no-AI flag");
                });
                helper.runAtTickTime(11L, () -> {
                    helper.assertFalse(MentalControlRuntime.isFrozen(zombie), "Zombie remained frozen after expiry");
                    recoveryStart[0] = zombie.getX();
                    recoveryStart[1] = zombie.getZ();
                    zombie.setTarget(villager);
                    helper.assertTrue(
                            zombie.getNavigation().moveTo(villager, 1.0),
                            "Zombie could not create a path after freeze expiry: ticks=" + zombie.tickCount
                                    + ", grounded=" + zombie.onGround() + ", position=" + zombie.position()
                    );
                });
                helper.runAtTickTime(16L, () -> {
                    var movedX = zombie.getX() - recoveryStart[0];
                    var movedZ = zombie.getZ() - recoveryStart[1];
                    helper.assertTrue(
                            movedX * movedX + movedZ * movedZ > 0.01,
                            "Zombie AI did not resume movement after freeze expiry"
                    );
                    finish(helper, controller, handle);
                });
            }
        },
        PERCEPTION_MULTI_SOURCE_OVERRIDE("perception_multi_source_override", 40) {
            @Override
            void run(GameTestHelper helper) {
                var controller = createController(helper);
                var zombie = helper.spawn(EntityTypes.ZOMBIE, 1, 2, 1);
                var cow = helper.spawn(EntityTypes.COW, 3, 2, 1);
                zombie.setPersistenceRequired();
                cow.setPersistenceRequired();
                zombie.setTarget(cow);
                var first = MentalPerceptionRuntime.apply(
                        controller,
                        zombie,
                        cow,
                        PERCEPTION_SOURCE,
                        100,
                        Long.MAX_VALUE
                );
                closeOnFinish(helper, first);
                var second = MentalPerceptionRuntime.apply(
                        controller,
                        zombie,
                        cow,
                        AcademyCraft.academy("gametest_mental_perception_secondary"),
                        100,
                        Long.MAX_VALUE
                );
                closeOnFinish(helper, second);
                var forced = new ControlHandle[1];

                helper.runAtTickTime(3L, () -> {
                    helper.assertValueEqual(
                            MentalPerceptionApi.perceptionDecision(zombie, cow),
                            PerceptionDecision.HIDDEN,
                            "Layered perception decision"
                    );
                    helper.assertFalse(
                            zombie.getSensing().hasLineOfSight(cow),
                            "Hidden target remained visible through Mob sensing"
                    );
                    helper.assertTrue(
                            zombie.getTarget() == null,
                            "Perception mask retained the hidden natural target"
                    );
                    var forcedHandle = forceTarget(controller, zombie, cow, 20L);
                    closeOnFinish(helper, forcedHandle);
                    forced[0] = forcedHandle;
                });
                helper.runAtTickTime(6L, () -> {
                    helper.assertValueEqual(
                            MentalPerceptionApi.perceptionDecision(zombie, cow),
                            PerceptionDecision.PASS,
                            "Explicit target did not override perception masking"
                    );
                    forced[0].close();
                    first.close();
                    helper.assertValueEqual(
                            MentalPerceptionApi.perceptionDecision(zombie, cow),
                            PerceptionDecision.HIDDEN,
                            "Closing one source removed the remaining perception mask"
                    );
                    second.close();
                    helper.assertValueEqual(
                            MentalPerceptionApi.perceptionDecision(zombie, cow),
                            PerceptionDecision.PASS,
                            "Closing every source did not restore perception"
                    );
                    helper.getLevel().getServer().getPlayerList().remove(controller);
                    helper.succeed();
                });
            }
        },
        RELATION_FORCE_TARGET_OVERRIDE("relation_force_target_override", 40) {
            @Override
            void run(GameTestHelper helper) {
                var controller = createController(helper);
                var zombie = helper.spawn(EntityTypes.ZOMBIE, 1, 2, 1);
                var skeleton = helper.spawn(EntityTypes.SKELETON, 3, 2, 1);
                zombie.setPersistenceRequired();
                skeleton.setPersistenceRequired();
                var zombieRelation = impression(controller, zombie);
                closeOnFinish(helper, zombieRelation);
                var skeletonRelation = impression(controller, skeleton);
                closeOnFinish(helper, skeletonRelation);
                var forcedTarget = forceTarget(controller, zombie, skeleton, 30L);
                closeOnFinish(helper, forcedTarget);

                helper.runAtTickTime(3L, () -> {
                    helper.assertValueEqual(
                            MentalControlApi.attackDecision(zombie, controller),
                            AttackDecision.DENY,
                            "Controller alliance decision"
                    );
                    helper.assertValueEqual(
                            MentalControlApi.attackDecision(skeleton, zombie),
                            AttackDecision.DENY,
                            "Roster alliance decision"
                    );
                    helper.assertValueEqual(
                            MentalControlApi.attackDecision(zombie, skeleton),
                            AttackDecision.ALLOW,
                            "Forced target relation override"
                    );
                    forcedTarget.close();
                    skeletonRelation.close();
                    zombieRelation.close();
                    helper.getLevel().getServer().getPlayerList().remove(controller);
                    helper.succeed();
                });
            }
        },
        IMPRESSION_GUARDIAN_HOSTILITY("impression_guardian_hostility", 40) {
            @Override
            void run(GameTestHelper helper) {
                var controller = createController(helper);
                var guardian = helper.spawn(EntityTypes.ZOMBIE, 1, 2, 1);
                var aggressor = helper.spawn(EntityTypes.SKELETON, 3, 2, 1);
                guardian.setPersistenceRequired();
                aggressor.setPersistenceRequired();
                var relation = impression(controller, guardian);
                closeOnFinish(helper, relation);

                MentalControlRuntime.alertImpressionAllies(controller, aggressor);
                helper.runAtTickTime(3L, () -> {
                    helper.assertTrue(
                            MentalControlRuntime.getForcedTarget(guardian) == aggressor,
                            "Impression-controlled mob did not become hostile to its controller's aggressor"
                    );
                    helper.assertTrue(
                            guardian.getTarget() == aggressor,
                            "Guardian mob did not adopt the derived hostile target"
                    );
                    relation.close();
                });
                helper.runAtTickTime(6L, () -> {
                    helper.assertTrue(
                            MentalControlRuntime.getForcedTarget(guardian) == null,
                            "Derived guardian hostility survived impression release"
                    );
                    helper.getLevel().getServer().getPlayerList().remove(controller);
                    helper.succeed();
                });
            }
        },
        IMPRESSION_STRICT_HOSTILITY_CHAIN("impression_strict_hostility_chain", 400) {
            @Override
            void run(GameTestHelper helper) {
                var level = helper.getLevel();
                var controller = createController(helper);
                GameType.SURVIVAL.updatePlayerAbilities(controller.getAbilities());
                controller.connection.markClientLoaded();
                var guardian = helper.spawn(EntityTypes.ZOMBIE, 1, 2, 1);
                var villager = helper.spawn(EntityTypes.VILLAGER, 4, 2, 1);
                var selfAggressor = helper.spawn(EntityTypes.SKELETON, 7, 2, 1);
                var controllerAggressor = helper.spawn(EntityTypes.PILLAGER, 10, 2, 1);
                var targetingAggressor = helper.spawn(EntityTypes.DROWNED, 13, 2, 1);
                guardian.setPersistenceRequired();
                villager.setPersistenceRequired();
                selfAggressor.setPersistenceRequired();
                controllerAggressor.setPersistenceRequired();
                targetingAggressor.setPersistenceRequired();
                villager.setPermanentlyInvulnerable(true);
                selfAggressor.setPermanentlyInvulnerable(true);
                controllerAggressor.setPermanentlyInvulnerable(true);
                targetingAggressor.setPermanentlyInvulnerable(true);
                selfAggressor.setNoAi(true);
                controllerAggressor.setNoAi(true);
                targetingAggressor.setNoAi(true);

                var relation = impression(controller, guardian);
                closeOnFinish(helper, relation);
                var explicitTarget = new ControlHandle[1];
                var controllerTarget = new ControlHandle[1];
                var newerGuardTarget = new ControlHandle[1];

                helper.startSequence().thenExecuteAfter(2, () -> {
                            guardian.setTarget(villager);
                            helper.assertTrue(
                                    guardian.getTarget() == null,
                                    "Impression allowed an ordinary villager target"
                            );
                            helper.assertValueEqual(
                                    MentalControlApi.attackDecision(guardian, villager),
                                    AttackDecision.DENY,
                                    "Ordinary hostility decision"
                            );

                            helper.assertTrue(
                                    guardian.hurtServer(
                                            level,
                                            level.damageSources().mobAttack(selfAggressor),
                                            2.0F
                                    ),
                                    "Guardian did not receive real retaliation damage"
                            );
                            helper.assertValueEqual(
                                    MentalControlApi.attackDecision(guardian, selfAggressor),
                                    AttackDecision.ALLOW,
                                    "Damage retaliation authorization"
                            );
                        }).thenWaitUntil(() -> {
                            helper.assertTrue(
                                    guardian.getLastHurtByMob() == selfAggressor,
                                    "Guardian did not record its real attacker"
                            );
                            helper.assertTrue(
                                    guardian.getTarget() == selfAggressor,
                                    "Guardian did not naturally retaliate against its attacker"
                            );
                        }).thenExecute(() -> {
                            var previousHealth = controller.getHealth();
                            helper.assertTrue(
                                    controller.hurtServer(
                                            level,
                                            level.damageSources().mobAttack(controllerAggressor),
                                            2.0F
                                    ),
                                    "Controller did not receive real guard-triggering damage"
                            );
                            helper.assertTrue(
                                    controller.getHealth() < previousHealth,
                                    "Controller damage event did not inflict health damage"
                            );
                        }).thenWaitUntil(() ->
                                helper.assertTrue(
                                        MentalControlRuntime.getForcedTarget(guardian) == controllerAggressor,
                                        "Controller damage did not trigger guardian hostility"
                                ))
                        .thenExecute(() -> {
                            var controllerTargetHandle = forceTarget(
                                    controller,
                                    targetingAggressor,
                                    controller,
                                    20L
                            );
                            closeOnFinish(helper, controllerTargetHandle);
                            controllerTarget[0] = controllerTargetHandle;
                            helper.assertTrue(
                                    targetingAggressor.getTarget() == controller,
                                    "Aggressor could not establish the controller as its final target"
                            );
                        }).thenWaitUntil(() ->
                                helper.assertTrue(
                                        MentalControlRuntime.getForcedTarget(guardian) == targetingAggressor,
                                        "Controller target event did not replace the guardian target"
                                ))
                        .thenExecute(() -> {
                            controllerTarget[0].close();
                            var explicitTargetHandle = forceTarget(controller, guardian, villager, 40L);
                            closeOnFinish(helper, explicitTargetHandle);
                            explicitTarget[0] = explicitTargetHandle;
                            var newerGuardTargetHandle = impressionGuardTarget(controller, guardian, controllerAggressor);
                            closeOnFinish(helper, newerGuardTargetHandle);
                            newerGuardTarget[0] = newerGuardTargetHandle;
                        }).thenWaitUntil(() -> {
                            helper.assertTrue(
                                    MentalControlRuntime.getForcedTarget(guardian) == villager,
                                    "Explicit ForceTarget did not override impression hostility"
                            );
                            helper.assertValueEqual(
                                    MentalControlApi.attackDecision(guardian, villager),
                                    AttackDecision.ALLOW,
                                    "Explicit ForceTarget hostility decision"
                            );
                            helper.assertTrue(
                                    guardian.getTarget() == villager,
                                    "Guardian did not adopt the explicit ForceTarget"
                            );
                        }).thenExecute(() -> explicitTarget[0].close())
                        .thenWaitUntil(() -> {
                            helper.assertTrue(
                                    MentalControlRuntime.getForcedTarget(guardian) == controllerAggressor,
                                    "Newer low-priority impression guard did not resume after explicit target release"
                            );
                            helper.assertTrue(
                                    guardian.getTarget() == controllerAggressor,
                                    "Guardian did not resume the derived impression target"
                            );
                        }).thenExecute(() -> {
                            relation.close();
                            GameType.CREATIVE.updatePlayerAbilities(controller.getAbilities());
                            villager.setPermanentlyInvulnerable(false);
                        }).thenWaitUntil(() -> {
                            helper.assertTrue(
                                    MentalControlRuntime.getForcedTarget(guardian) == null,
                                    "Impression guard target survived relation release"
                            );
                            helper.assertTrue(
                                    newerGuardTarget[0].isClosed(),
                                    "Derived impression guard handle remained active after relation release"
                            );
                            helper.assertValueEqual(
                                    MentalControlApi.attackDecision(guardian, villager),
                                    AttackDecision.PASS,
                                    "Released impression retained a hostility restriction"
                            );
                        }).thenWaitUntil(() ->
                                helper.assertTrue(
                                        guardian.getTarget() == villager,
                                        "Zombie target selector did not autonomously recover after impression release"
                                ))
                        .thenExecute(() -> {
                            villager.setPermanentlyInvulnerable(true);
                            newerGuardTarget[0].close();
                            helper.getLevel().getServer().getPlayerList().remove(controller);
                        }).thenSucceed();
            }
        },
        IMPRESSION_INTERNAL_ANGER_WHITELIST("impression_internal_anger_whitelist", 50) {
            @Override
            void run(GameTestHelper helper) {
                var level = helper.getLevel();
                var controller = createController(helper);
                var neutral = helper.spawn(EntityTypes.ZOMBIFIED_PIGLIN, 1, 2, 1);
                var brainMob = helper.spawn(EntityTypes.PIGLIN, 4, 2, 1);
                var outsider = helper.spawn(EntityTypes.VILLAGER, 7, 2, 1);
                var aggressor = helper.spawn(EntityTypes.SKELETON, 10, 2, 1);
                neutral.setPersistenceRequired();
                brainMob.setPersistenceRequired();
                outsider.setPersistenceRequired();
                aggressor.setPersistenceRequired();
                outsider.setPermanentlyInvulnerable(true);
                aggressor.setPermanentlyInvulnerable(true);
                outsider.setNoAi(true);
                aggressor.setNoAi(true);

                var neutralRelation = impression(controller, neutral);
                closeOnFinish(helper, neutralRelation);
                var brainRelation = impression(controller, brainMob);
                closeOnFinish(helper, brainRelation);
                neutral.setPersistentAngerTarget(EntityReference.of(outsider));
                neutral.setTimeToRemainAngry(200L);
                brainMob.getBrain().setMemory(MemoryModuleType.ANGRY_AT, outsider.getUUID());
                brainMob.getBrain().setMemory(MemoryModuleType.UNIVERSAL_ANGER, true);
                brainMob.getBrain().setMemory(MemoryModuleType.ATTACK_TARGET, outsider);

                helper.runAtTickTime(3L, () -> {
                    helper.assertTrue(
                            neutral.getPersistentAngerTarget() == null && !neutral.isAngry(),
                            "Impression retained unauthorized persistent anger"
                    );
                    helper.assertTrue(
                            brainMob.getBrain().getMemory(MemoryModuleType.ANGRY_AT).isEmpty(),
                            "Impression retained unauthorized ANGRY_AT memory"
                    );
                    helper.assertTrue(
                            brainMob.getBrain().getMemory(MemoryModuleType.UNIVERSAL_ANGER).isEmpty(),
                            "Impression retained universal anger"
                    );
                    helper.assertTrue(
                            brainMob.getBrain().getMemory(MemoryModuleType.ATTACK_TARGET).isEmpty(),
                            "Impression retained an unauthorized Brain attack target"
                    );
                    helper.assertTrue(
                            neutral.hurtServer(
                                    level,
                                    level.damageSources().mobAttack(aggressor),
                                    2.0F
                            ),
                            "Neutral mob did not receive retaliation damage"
                    );
                });

                helper.runAtTickTime(7L, () -> {
                    var angerTarget = neutral.getPersistentAngerTarget();
                    helper.assertTrue(
                            angerTarget != null && angerTarget.matches(aggressor),
                            "Authorized retaliation did not become persistent anger"
                    );
                    helper.assertValueEqual(
                            MentalControlApi.attackDecision(neutral, aggressor),
                            AttackDecision.ALLOW,
                            "Authorized persistent anger decision"
                    );
                    brainRelation.close();
                    neutralRelation.close();
                    helper.getLevel().getServer().getPlayerList().remove(controller);
                    helper.succeed();
                });
            }
        },
        DIRECT_FLYING_MOBS_PATH("direct_flying_mobs_path", 220) {
            @Override
            void run(GameTestHelper helper) {
                var controller = createController(helper);
                var ghast = helper.spawn(EntityTypes.GHAST, 2, 10, 0);
                var phantom = helper.spawn(EntityTypes.PHANTOM, 2, 16, 1);
                var blaze = helper.spawn(EntityTypes.BLAZE, 2, 5, 3);
                var vex = helper.spawn(EntityTypes.VEX, 2, 21, 4);
                var subjects = new Mob[]{ghast, phantom, blaze, vex};
                for (var subject : subjects) subject.setPersistenceRequired();

                var destinations = new Vec3[]{
                        helper.absoluteVec(new Vec3(8.5, 10.0, 0.5)),
                        helper.absoluteVec(new Vec3(8.5, 16.0, 1.5)),
                        helper.absoluteVec(new Vec3(8.5, 8.0, 3.5)),
                        helper.absoluteVec(new Vec3(8.5, 21.0, 4.5))
                };
                var handles = new ControlHandle[subjects.length];
                var closestDistanceSqr = new double[subjects.length];
                for (var i = 0; i < subjects.length; i++) {
                    var handlesHandle = moveTo(controller, subjects[i], destinations[i]);
                    closeOnFinish(helper, handlesHandle);
                    handles[i] = handlesHandle;
                    closestDistanceSqr[i] = subjects[i].position().distanceToSqr(destinations[i]);
                }
                helper.onEachTick(() -> {
                    for (var i = 0; i < subjects.length; i++) {
                        closestDistanceSqr[i] = Math.min(
                                closestDistanceSqr[i],
                                subjects[i].position().distanceToSqr(destinations[i])
                        );
                    }
                });

                helper.runAtTickTime(200L, () -> {
                    var names = new String[]{"Ghast", "Phantom", "Blaze", "Vex"};
                    for (var i = 0; i < subjects.length; i++) {
                        helper.assertTrue(handles[i].isClosed(), names[i]
                                + " move-to lease remained active: closestDistanceSqr="
                                + closestDistanceSqr[i] + ", failure="
                                + handles[i].failureReason().orElse(null));
                        helper.assertTrue(handles[i].failureReason().isEmpty(), names[i]
                                + " movement failed: " + handles[i].failureReason().orElse(null)
                                + ", closestDistanceSqr=" + closestDistanceSqr[i]);
                        helper.assertTrue(closestDistanceSqr[i] <= 1.0, names[i]
                                + " never entered the one-block arrival radius: closestDistanceSqr="
                                + closestDistanceSqr[i]);
                        handles[i].close();
                    }
                    helper.getLevel().getServer().getPlayerList().remove(controller);
                    helper.succeed();
                });
            }
        },
        WITHER_FLIGHT_PATH("wither_flight_path", 180) {
            @Override
            void run(GameTestHelper helper) {
                var controller = createController(helper);
                var wither = helper.spawn(EntityTypes.WITHER, 2, 8, 1);
                wither.setPersistenceRequired();
                wither.setInvulnerableTicks(0);
                var destination = helper.absoluteVec(new Vec3(8.5, 10.0, 1.5));
                var handle = moveTo(controller, wither, destination);
                closeOnFinish(helper, handle);
                var closestDistanceSqr = new double[]{wither.position().distanceToSqr(destination)};
                helper.onEachTick(() -> closestDistanceSqr[0] = Math.min(
                        closestDistanceSqr[0], wither.position().distanceToSqr(destination)));

                helper.runAtTickTime(160L, () -> {
                    helper.assertTrue(handle.isClosed(), "Wither move-to lease remained active: closestDistanceSqr="
                            + closestDistanceSqr[0] + ", failure=" + handle.failureReason().orElse(null));
                    helper.assertTrue(handle.failureReason().isEmpty(),
                            "Wither movement failed: " + handle.failureReason().orElse(null)
                                    + ", closestDistanceSqr=" + closestDistanceSqr[0]);
                    helper.assertTrue(closestDistanceSqr[0] <= 1.0,
                            "Wither never entered the one-block arrival radius: closestDistanceSqr="
                                    + closestDistanceSqr[0]);
                    finish(helper, controller, handle);
                });
            }
        },
        WARDEN_FORCE_TARGET("warden_force_target", 90) {
            @Override
            void run(GameTestHelper helper) {
                var controller = createController(helper);
                var warden = helper.spawn(EntityTypes.WARDEN, 1, 2, 1);
                var target = helper.spawn(EntityTypes.WARDEN, 3, 2, 1);
                warden.setPersistenceRequired();
                target.setPersistenceRequired();
                target.setNoAi(true);
                var initialHealth = target.getHealth();
                var handle = forceTarget(controller, warden, target, 80L);
                closeOnFinish(helper, handle);

                helper.runAtTickTime(2L, () -> {
                    helper.assertTrue(
                            MentalControlRuntime.getForcedTarget(warden) == target,
                            "Warden lost the effective forced target"
                    );
                    helper.assertTrue(
                            warden.getBrain().getMemory(MemoryModuleType.ATTACK_TARGET).orElse(null) == target,
                            "Warden brain did not retain ATTACK_TARGET"
                    );
                    helper.assertFalse(warden.canTargetEntity(target),
                            "Test fixture no longer exercises an entity-specific target rejection");
                    helper.assertTrue(warden.isAggressive(),
                            "Generic forced-combat executor did not activate immediately");
                });
                helper.runAtTickTime(70L, () -> {
                    helper.assertTrue(target.getHealth() < initialHealth,
                            "Controlled Warden did not damage another Warden within 3.5 seconds");
                    finish(helper, controller, handle);
                });
            }
        },
        WARDEN_PATH_RELATION_AND_DIG_GUARD("warden_path_relation_and_dig_guard", 220) {
            @Override
            void run(GameTestHelper helper) {
                var controller = createController(helper);
                var warden = helper.spawn(EntityTypes.WARDEN, 2, 2, 1);
                var cow = helper.spawn(EntityTypes.COW, 2, 2, 4);
                cow.setPersistenceRequired();
                cow.setNoAi(true);
                var destination = helper.absoluteVec(Vec3.atBottomCenterOf(
                        new BlockPos(6, 2, 1)
                ));
                var pathHandle = MentalControlApi.apply(ControlRequest.permanent(
                        controller,
                        warden,
                        SOURCE,
                        100,
                        new ControlDirective.MoveTo(new ControlDestination.Position(
                                helper.getLevel().dimension().identifier(),
                                destination
                        ))
                ));
                closeOnFinish(helper, pathHandle);
                var closestDistanceSqr = new double[]{warden.position().distanceToSqr(destination)};
                helper.onEachTick(() -> closestDistanceSqr[0] = Math.min(
                        closestDistanceSqr[0], warden.position().distanceToSqr(destination)));

                helper.runAtTickTime(100L, () -> {
                    helper.assertTrue(pathHandle.isClosed(), "Warden move-to lease did not complete: distanceSqr="
                            + warden.position().distanceToSqr(destination)
                            + ", failure=" + pathHandle.failureReason().orElse(null));
                    helper.assertTrue(
                            closestDistanceSqr[0] <= 1.0,
                            "Warden never entered the one-block arrival radius: closestDistanceSqr="
                                    + closestDistanceSqr[0]
                    );

                    var relation = impression(controller, warden);
                    closeOnFinish(helper, relation);
                    warden.increaseAngerAt(cow, 150, false);
                    var oldHealth = cow.getHealth();
                    var hurt = cow.hurtServer(
                            helper.getLevel(),
                            helper.getLevel().damageSources().sonicBoom(warden),
                            10.0F
                    );
                    helper.assertFalse(hurt, "Impression-controlled Warden damaged an unauthorized creature");
                    helper.assertValueEqual(cow.getHealth(), oldHealth, "Unauthorized Warden damage changed health");

                    warden.getBrain().eraseMemory(MemoryModuleType.DIG_COOLDOWN);
                    warden.setPose(Pose.DIGGING);
                    var relationStart = warden.position();
                    helper.runAtTickTime(170L, () -> {
                        helper.assertTrue(warden.isAlive() && !warden.isRemoved(),
                                "Controlled Warden disappeared through its digging activity");
                        helper.assertFalse(warden.hasPose(Pose.DIGGING),
                                "Controlled Warden remained in the digging pose");
                        helper.assertTrue(warden.getBrain().getMemory(MemoryModuleType.ATTACK_TARGET).isEmpty(),
                                "Impression-controlled Warden retained its special AI attack target");
                        helper.assertTrue(warden.position().distanceToSqr(relationStart) < 1.0,
                                "Impression-controlled Warden followed its original special AI route");
                        relation.close();
                        finish(helper, controller, pathHandle);
                    });
                });
            }
        },
        WITHER_THREE_HEAD_TARGET("wither_three_head_target", 50) {
            @Override
            void run(GameTestHelper helper) {
                var controller = createController(helper);
                var wither = helper.spawn(EntityTypes.WITHER, 1, 4, 1);
                var cow = helper.spawn(EntityTypes.COW, 3, 2, 1);
                wither.setPersistenceRequired();
                wither.setInvulnerableTicks(0);
                cow.setPersistenceRequired();
                var handle = forceTarget(controller, wither, cow, 35L);
                closeOnFinish(helper, handle);

                helper.runAtTickTime(5L, () -> {
                    for (var head = 0; head < 3; head++) {
                        helper.assertValueEqual(
                                wither.getAlternativeTarget(head),
                                cow.getId(),
                                "Wither head " + head + " target"
                        );
                    }
                    finish(helper, controller, handle);
                });
            }
        },
        DRAGON_PHASE_CONTROL("dragon_phase_control", 400) {
            @Override
            void run(GameTestHelper helper) {
                var controller = createController(helper);
                var dragon = helper.spawn(EntityTypes.ENDER_DRAGON, 1, 20, 1);
                var cow = helper.spawn(EntityTypes.COW, 3, 2, 1);
                cow.setPersistenceRequired();
                var handle = forceTarget(controller, dragon, cow, 35L);
                closeOnFinish(helper, handle);
                var destination = helper.absoluteVec(new Vec3(8.5, 20.0, 1.5));
                var closestDistanceSqr = new double[]{dragon.position().distanceToSqr(destination)};
                helper.onEachTick(() -> closestDistanceSqr[0] = Math.min(
                        closestDistanceSqr[0], dragon.position().distanceToSqr(destination)));

                helper.runAtTickTime(5L, () -> {
                    helper.assertValueEqual(
                            dragon.getPhaseManager().getCurrentPhase().getPhase(),
                            EnderDragonPhase.STRAFE_PLAYER,
                            "Dragon forced-target phase"
                    );
                    handle.close();
                    var moveHandle = moveTo(controller, dragon, destination);
                    closeOnFinish(helper, moveHandle);
                    helper.runAtTickTime(360L, () -> {
                        helper.assertTrue(moveHandle.isClosed(),
                                "Dragon move-to lease remained active: closestDistanceSqr="
                                        + closestDistanceSqr[0] + ", failure="
                                        + moveHandle.failureReason().orElse(null)
                                        + ", alive=" + dragon.isAlive()
                                        + ", noAi=" + dragon.isNoAi()
                                        + ", phase=" + dragon.getPhaseManager().getCurrentPhase().getPhase()
                                        + ", movement=" + dragon.getDeltaMovement());
                        helper.assertTrue(moveHandle.failureReason().isEmpty(),
                                "Dragon movement failed: " + moveHandle.failureReason().orElse(null));
                        helper.assertTrue(closestDistanceSqr[0] <= 1.0,
                                "Dragon never entered the one-block arrival radius: closestDistanceSqr="
                                        + closestDistanceSqr[0]);
                        var viewHandle = MentalControlApi.apply(ControlRequest.permanent(
                                controller,
                                dragon,
                                SOURCE,
                                100,
                                new ControlDirective.LookAt(cow.getUUID())
                        ));
                        closeOnFinish(helper, viewHandle);
                        helper.runAtTickTime(370L, () -> {
                            var delta = cow.getEyePosition().subtract(dragon.getEyePosition());
                            var expectedYaw = (float) (Mth.atan2(delta.z, delta.x) * 180.0 / Mth.PI) - 90.0F;
                            helper.assertTrue(Mth.degreesDifferenceAbs(
                                            dragon.getYRot(), expectedYaw) <= 5.0F,
                                    "Dragon view control was overwritten by its phase AI");
                            viewHandle.close();
                            moveHandle.close();
                            helper.getLevel().getServer().getPlayerList().remove(controller);
                            helper.succeed();
                        });
                    });
                });
            }
        };

        private static final Codec<Scenario> CODEC = Codec.STRING.comapFlatMap(
                name -> {
                    for (var scenario : values()) {
                        if (scenario.serializedName.equals(name)) return DataResult.success(scenario);
                    }
                    return DataResult.error(() -> "Unknown Mentalout GameTest scenario: " + name);
                },
                scenario -> scenario.serializedName
        );

        private final String serializedName;
        private final int maxTicks;

        Scenario(String serializedName, int maxTicks) {
            this.serializedName = serializedName;
            this.maxTicks = maxTicks;
        }

        abstract void run(GameTestHelper helper);
    }

    private static final class MentaloutTestInstance extends GameTestInstance {
        private static final MapCodec<MentaloutTestInstance> CODEC = RecordCodecBuilder.mapCodec(instance -> {
            var scenario = Scenario.CODEC.fieldOf("scenario").forGetter((MentaloutTestInstance test) -> test.scenario);
            var data = TestData.CODEC.forGetter((MentaloutTestInstance test) -> test.info());
            return instance.group(scenario, data).apply(instance, MentaloutTestInstance::new);
        });

        private final Scenario scenario;

        private MentaloutTestInstance(
                Scenario scenario,
                TestData<Holder<TestEnvironmentDefinition<?>>> info
        ) {
            super(info);
            this.scenario = scenario;
        }

        @Override
        public void run(GameTestHelper helper) {
            loadArena(helper);
            prepareArena(helper);
            scenario.run(helper);
        }

        @Override
        public MapCodec<? extends GameTestInstance> codec() {
            return CODEC;
        }

        @Override
        protected MutableComponent typeDescription() {
            return Component.literal("Mentalout " + scenario.name().toLowerCase(Locale.ROOT));
        }
    }
}
