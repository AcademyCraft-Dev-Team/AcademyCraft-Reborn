package org.academy.internal.common.ability.mentalout.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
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
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.util.Mth;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.SavedDataStorage;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.entitycontrol.*;
import org.academy.internal.common.ability.mentalout.control.MentalControlMemory;
import org.academy.internal.common.ability.mentalout.control.CubeMobMoveControlAccess;
import org.academy.internal.common.ability.mentalout.control.GroupControlRuntime;
import org.academy.internal.common.ability.mentalout.control.ImpressionRidingManager;
import org.academy.internal.common.ability.mentalout.control.MentalControlRuntime;
import org.academy.internal.common.ability.mentalout.control.MentalPerceptionRuntime;
import org.academy.internal.common.ability.mentalout.control.WorkOrderData;
import org.academy.internal.common.ability.mentalout.targeting.MentaloutTargeting;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.academy.internal.common.entitycontrol.GameTestAttributes.requireAttribute;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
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
            if (scenario.serializedName.startsWith("acr_") && !Boolean.getBoolean("academy.acrMentaloutTests")) continue;
            // Each scenario owns its environment batch. The vanilla runner executes tests in the
            // same environment concurrently, which makes server-player and entity-ticking tests
            // interfere with one another even when their structures are spatially separated.
            var environment = event.registerEnvironment(
                    AcademyCraft.academy("mentalout/" + scenario.serializedName),
                    new TestEnvironmentDefinition.AllOf(List.of())
            );
            var data = new TestData<>(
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
        player.snapTo(position.x, position.y, position.z, 0.0F, 0.0F);
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        if (Boolean.getBoolean("academy.acrMentaloutTests")) {
            // Mod login hooks send real payloads; the synthetic player must negotiate those channels.
            NetworkRegistry.configureMockConnection(connection);
        }
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.connection.markClientLoaded();
        player.setGameMode(mode);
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

    private static void prepareArena(GameTestHelper helper) {
        for (var x = -2; x <= 16; x++) {
            for (var z = -2; z <= 4; z++) {
                helper.setBlock(x, 1, z, Blocks.STONE);
            }
        }
    }

    private static Mob spawnAcrMob(GameTestHelper helper, String id, int x) {
        var type = BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier.parse(id))
                .orElseThrow(() -> new IllegalStateException("Installed ACR entity is not registered: " + id));
        var entity = helper.spawn(type, x, 2, 1);
        if (!(entity instanceof Mob mob)) throw new IllegalStateException("Not a Mob: " + id);
        mob.setPersistenceRequired();
        helper.assertFalse(mob.isNoAi(), id + " spawned without autonomous AI");
        return mob;
    }

    private static void acrMove(GameTestHelper helper, String id, boolean flying) {
        prepareArena(helper);
        var controller = createController(helper);
        var subject = spawnAcrMob(helper, id, 2);
        var destination = helper.absoluteVec(Vec3.atBottomCenterOf(new BlockPos(9, flying ? 5 : 2, 1)));
        var handle = MentalControlApi.apply(ControlRequest.permanent(controller, subject, SOURCE, 100,
                new ControlDirective.MoveTo(new ControlDestination.Position(
                        helper.getLevel().dimension().identifier(), destination))));
        var closest = new double[]{subject.position().distanceToSqr(destination)};
        helper.onEachTick(() -> closest[0] = Math.min(closest[0], subject.position().distanceToSqr(destination)));
        helper.runAtTickTime(120, () -> {
            helper.assertTrue(closest[0] <= 1.21, id + " did not arrive, closest distance squared=" + closest[0]
                    + ", terminal state=" + handle.state());
            helper.assertFalse(subject.isNoAi(), id + " retained vanilla NoAI after movement");
            finish(helper, controller, handle);
        });
    }

    private static void acrCombat(GameTestHelper helper, String id) {
        prepareArena(helper);
        var controller = createController(helper);
        var subject = spawnAcrMob(helper, id, 3);
        var target = helper.spawn(EntityTypes.COW, 5, 2, 1);
        target.setNoAi(true); // Stationary dummy only; the controlled mod entity keeps its own AI enabled.
        var initialHealth = target.getHealth();
        var handle = forceTarget(controller, subject, target, 145L);
        helper.runAtTickTime(120, () -> {
            helper.assertTrue(target.getHealth() < initialHealth || !target.isAlive(),
                    id + " did not damage the assigned victim; forced target=" + MentalControlApi.inspect(
                            subject, ControlCapability.FORCE_TARGET));
            helper.assertFalse(subject.isNoAi(), id + " required vanilla NoAI for forced combat");
            finish(helper, controller, handle);
        });
    }

    private static void acrWork(GameTestHelper helper, String id, boolean farm) {
        prepareArena(helper);
        var controller = createController(helper);
        var worker = spawnAcrMob(helper, id, 2);
        var target = helper.absolutePos(new BlockPos(5, 2, 1));
        var supply = helper.absolutePos(new BlockPos(1, 2, 3));
        if (farm) {
            helper.setBlock(5, 1, 1, Blocks.DIRT);
            helper.setBlock(1, 2, 3, Blocks.CHEST);
            var chest = (Container) Objects.requireNonNull(helper.getLevel().getBlockEntity(supply));
            chest.setItem(0, new ItemStack(Items.WHEAT_SEEDS, 16));
        } else {
            helper.setBlock(5, 2, 1, Blocks.STONE);
        }
        var settings = new WorkSettings(farm ? WorkSettings.Mode.FARMING : WorkSettings.Mode.MINING,
                farm, !farm, farm, false, List.of(farm ? "minecraft:wheat" : "minecraft:stone"),
                farm ? Optional.of(supply) : Optional.empty(), Optional.empty());
        var region = new BlockWorkRegion(helper.getLevel().dimension().identifier(),
                farm ? target.below() : target, target);
        GroupControlApi.dispatch(new GroupControlRequest(controller, SOURCE, List.of(worker),
                new GroupControlCommand.Work(region, settings), 1000));
        helper.runAtTickTime(150, () -> {
            var block = helper.getLevel().getBlockState(target);
            helper.assertTrue(farm ? block.is(Blocks.WHEAT) : block.isAir(),
                    id + (farm ? " did not plant wheat: " : " did not mine stone: ") + block);
            GroupControlRuntime.cancelWork(helper.getLevel().getServer(), controller.getUUID(), Set.of(worker.getUUID()));
            if (farm) {
                var chest = (Container) Objects.requireNonNull(helper.getLevel().getBlockEntity(supply));
                helper.assertValueEqual(chest.countItem(Items.WHEAT_SEEDS)
                        + controller.getInventory().countItem(Items.WHEAT_SEEDS), 15, "Exactly one seed");
            } else {
                helper.assertValueEqual(controller.getInventory().countItem(Items.COBBLESTONE), 1, "Exactly one drop");
            }
            helper.assertFalse(worker.isNoAi(), id + " required NoAI for work");
            helper.getLevel().getServer().getPlayerList().remove(controller);
            helper.succeed();
        });
    }

    private static void deerRidingInput(GameTestHelper helper) {
        prepareArena(helper);
        var controller = createController(helper);
        var id = "twilightforest:deer";
        var subject = spawnAcrMob(helper, id, 3);
        var relation = impression(controller, subject);
        helper.assertValueEqual(ImpressionRidingManager.requestMount(controller, subject),
                ImpressionRidingManager.MountResult.PENDING, "Direct ride input request was refused");
        var initial = new Vec3[]{subject.position()};
        helper.runAtTickTime(3, () -> {
            helper.assertTrue(controller.getVehicle() == subject, "Direct-control mount did not start");
            initial[0] = subject.position();
            controller.setYRot(-90);
            controller.setXRot(0);
            controller.setLastClientInput(new Input(true, false, false, false, false, false, true));
        });
        helper.runAtTickTime(30, () -> {
            helper.assertTrue(subject.getX() > initial[0].x + 0.75,
                    id + " did not move with direct-control input");
            helper.assertFalse(subject.isNoAi(), id + " required NoAI for direct-control input");
            relation.close();
        });
        helper.runAtTickTime(35, () -> {
            helper.assertFalse(controller.isPassenger(), "Direct-control input did not release the rider");
            helper.assertTrue(MentalControlApi.inspect(subject, ControlCapability.DIRECT_CONTROL).isEmpty(),
                    "Direct-control binding survived release");
            finish(helper, controller, relation);
        });
    }


    private enum Scenario {
        ACR_MOVE_BEAR("acr_move_bear", 155) {
            @Override void run(GameTestHelper helper) { acrMove(helper, "alexsmobs:grizzly_bear", false); }
        },
        ACR_MOVE_FLY("acr_move_fly", 155) {
            @Override void run(GameTestHelper helper) { acrMove(helper, "alexsmobs:hummingbird", true); }
        },
        ACR_MOVE_DINOSAUR("acr_move_dinosaur", 155) {
            @Override void run(GameTestHelper helper) { acrMove(helper, "alexscaves:vallumraptor", false); }
        },
        ACR_COMBAT_CATACLYSM("acr_combat_cataclysm", 155) {
            @Override void run(GameTestHelper helper) { acrCombat(helper, "cataclysm:ender_golem"); }
        },
        ACR_COMBAT_GAIA("acr_combat_gaia", 155) {
            @Override void run(GameTestHelper helper) { acrCombat(helper, "grimoireofgaia:bone_knight"); }
        },
        ACR_COMBAT_MUTANT("acr_combat_mutant", 155) {
            @Override void run(GameTestHelper helper) { acrCombat(helper, "mutantmonsters:mutant_zombie"); }
        },
        ACR_MINE_GUARD("acr_mine_guard", 170) {
            @Override void run(GameTestHelper helper) { acrWork(helper, "guardvillagers:guard", false); }
        },
        ACR_PLANT_MAID("acr_plant_maid", 170) {
            @Override void run(GameTestHelper helper) { acrWork(helper, "touhou_little_maid:maid", true); }
        },
        ACR_DIRECT_TWILIGHT("acr_direct_twilight", 60) {
            @Override void run(GameTestHelper helper) { deerRidingInput(helper); }
        },
        DIRECT_IDLE_VIEW("direct_idle_view", 20) {
            @Override void run(GameTestHelper helper) {
                var controller = createController(helper);
                var cow = helper.spawn(EntityTypes.COW, 3, 2, 1);
                cow.setYRot(123); cow.setYHeadRot(123); cow.setYBodyRot(123); cow.setXRot(-12);
                var handle = MentalControlApi.apply(ControlRequest.permanent(
                        controller, cow, SOURCE, 300, new ControlDirective.DirectControl()));
                helper.runAtTickTime(5, () -> {
                    helper.assertTrue(Math.abs(Mth.wrapDegrees(cow.getYRot() - 123)) < 0.01,
                            "Waiting for controller input must preserve yaw: " + cow.getYRot());
                    helper.assertTrue(Math.abs(cow.getXRot() + 12) < 0.01,
                            "Waiting for controller input must preserve pitch: " + cow.getXRot());
                    finish(helper, controller, handle);
                });
            }
        },
        WORK_TICK_CLOCK("work_tick_clock", 20) {
            @Override void run(GameTestHelper helper) {
                var level = helper.getLevel();
                var budget = WorkScheduling.budget(level);
                var before = budget.metrics();
                long gameTime = level.getGameTime();
                var levelData = (ServerLevelData) level.getLevelData();
                try {
                    levelData.setGameTime(gameTime + 1);
                    var after = WorkScheduling.budget(level).metrics();
                    helper.assertTrue(before.tick() == after.tick() && Arrays.equals(before.used(), after.used()),
                            "Advancing world time inside a server tick reset the shared budget");
                    var nether = level.getServer().getLevel(Level.NETHER);
                    helper.assertTrue(nether != null && WorkScheduling.budget(nether) == budget,
                            "Different dimensions obtained independent server budgets");
                } finally { levelData.setGameTime(gameTime); }
                helper.succeed();
            }
        },
        WORK_RETURN_FAIRNESS("work_return_fairness", 100) {
            @Override void run(GameTestHelper helper) {
                var controller = createController(helper);
                var server = helper.getLevel().getServer();
                var data = WorkOrderData.get(server);
                for (int slot = 0; slot < controller.getInventory().getNonEquipmentItems().size(); slot++) {
                    controller.getInventory().setItem(slot, new ItemStack(Items.COBBLESTONE, 64));
                }
                var keys = new ArrayList<String>();
                var pos = helper.absolutePos(BlockPos.ZERO);
                for (int i = 0; i < 32; i++) {
                    var cargo = new ArrayList<ItemStack>();
                    if (i < 8) for (int stack = 0; stack < 64; stack++) cargo.add(new ItemStack(Items.DIAMOND, 64));
                    var entry = new WorkOrderData.Entry(controller.getUUID().toString(), UUID.randomUUID().toString(), SOURCE,
                            helper.getLevel().dimension().identifier(), pos, pos, WorkSettings.defaults(), 100, false, cargo).asReturning();
                    data.put(entry); keys.add(entry.key());
                }
                helper.runAtTickTime(40, () -> {
                    helper.assertTrue(data.entries().stream().noneMatch(entry -> entry.key().equals(keys.get(8))),
                            "Slow cargo returns starved later entries in the recovery cursor");
                    keys.forEach(data::remove);
                    server.getPlayerList().remove(controller);
                    helper.succeed();
                });
            }
        },
        WORK_SPLIT_RESTORE("work_split_restore", 160) {
            @Override void run(GameTestHelper helper) {
                var controller = createController(helper);
                var first = helper.spawn(EntityTypes.VILLAGER, 2, 2, 1);
                var second = helper.spawn(EntityTypes.VILLAGER, 3, 2, 1);
                MentalControlMemory.remember(controller, first);
                var region = new BlockWorkRegion(helper.getLevel().dimension().identifier(),
                        helper.absolutePos(new BlockPos(2, 2, 1)), helper.absolutePos(new BlockPos(5, 2, 1)));
                GroupControlApi.dispatch(new GroupControlRequest(controller, SOURCE, List.of(first, second),
                        new GroupControlCommand.Work(region, WorkSettings.defaults()), 1000));
                GroupControlRuntime.clear();
                MentalControlMemory.forget(controller, second);
                helper.runAtTickTime(20, () -> {
                    helper.assertTrue(GroupControlApi.inspect(first).isPresent(), "First recovery wave did not start");
                    helper.assertTrue(GroupControlApi.inspect(second).isEmpty(), "Uncontrolled worker must not resume");
                    MentalControlMemory.remember(controller, second);
                });
                helper.runAtTickTime(50, () -> {
                    helper.assertTrue(GroupControlApi.inspect(second).isPresent(), "Second recovery wave did not start");
                    helper.assertValueEqual(GroupControlRuntime.activeWorkGroups(), 1, "Recovery waves created independent claim tables");
                    GroupControlApi.cancelWork(helper.getLevel().getServer(), controller.getUUID(), Set.of(first.getUUID(), second.getUUID()));
                    helper.getLevel().getServer().getPlayerList().remove(controller);
                    helper.succeed();
                });
            }
        },
        WORK_FARM_PAUSE("work_farm_pause", 200) {
            @Override void run(GameTestHelper helper) {
                var controller = createController(helper);
                var first = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
                var second = helper.spawn(EntityTypes.VILLAGER, 2, 2, 1);
                var pos = helper.absolutePos(new BlockPos(10, 2, 1));
                helper.getLevel().setBlock(pos.below(), Blocks.FARMLAND.defaultBlockState(), 3);
                helper.getLevel().setBlock(pos, ((CropBlock) Blocks.WHEAT).getStateForAge(7), 3);
                var settings = new WorkSettings(WorkSettings.Mode.FARMING, true, true, false, false, List.of(), Optional.empty(), Optional.empty());
                var region = new BlockWorkRegion(helper.getLevel().dimension().identifier(), pos, pos);
                GroupControlApi.dispatch(new GroupControlRequest(controller, SOURCE, List.of(first, second),
                        new GroupControlCommand.Work(region, settings), 1000));
                var paused = new LivingEntity[1];
                helper.runAtTickTime(5, () -> {
                    paused[0] = GroupControlApi.inspect(first).orElseThrow().currentBlock().isPresent() ? first : second;
                    GroupControlApi.pauseWork(helper.getLevel().getServer(), controller.getUUID(), Set.of(paused[0].getUUID()), true);
                    helper.assertTrue(GroupControlApi.inspect(paused[0]).orElseThrow().currentBlock().isEmpty(), "Paused farm retained its claim");
                });
                helper.runAtTickTime(140, () -> {
                    helper.assertTrue(helper.getLevel().getBlockState(pos).isAir(), "Other worker could not acquire the released crop");
                    helper.assertTrue(MentalControlApi.hasAiTakeover(paused[0]), "Pause released exclusive AI control");
                    GroupControlApi.cancelWork(helper.getLevel().getServer(), controller.getUUID(), Set.of(first.getUUID(), second.getUUID()));
                    helper.getLevel().getServer().getPlayerList().remove(controller);
                    helper.succeed();
                });
            }
        },
        WORK_DISK_SAVE("work_disk_save", 100) {
            @Override void run(GameTestHelper helper) {
                try {
                    var folder = helper.getLevel().getServer().getWorldPath(LevelResource.ROOT)
                            .resolve("mental-work-storage-test");
                    Files.createDirectories(folder);
                    var owner = UUID.randomUUID(); var worker = UUID.randomUUID();
                    var data = new WorkOrderData();
                    var entry = new WorkOrderData.Entry(owner.toString(), worker.toString(), SOURCE,
                            helper.getLevel().dimension().identifier(), BlockPos.ZERO, BlockPos.ZERO,
                            WorkSettings.defaults(), 100, true, List.of(new ItemStack(Items.DIAMOND, 9))).asReturning();
                    data.put(entry);
                    try (var storage = new SavedDataStorage(null, folder,
                            DataFixers.getDataFixer(), helper.getLevel().registryAccess())) {
                        storage.set(WorkOrderData.TYPE, data);
                        storage.saveAndJoin();
                    }
                    try (var storage = new SavedDataStorage(null, folder,
                            DataFixers.getDataFixer(), helper.getLevel().registryAccess())) {
                        var restored = storage.computeIfAbsent(WorkOrderData.TYPE).selected(owner, List.of(worker));
                        helper.assertValueEqual(restored.size(), 1, "Disk reload lost the pending return");
                        helper.assertValueEqual(restored.getFirst().cargo().getFirst().getCount(), 9, "Disk reload changed cargo");
                        helper.assertTrue(restored.getFirst().paused() && restored.getFirst().returning(), "Disk reload resumed a cancelled order");
                        helper.assertTrue(restored.getFirst().orderId().equals(entry.orderId()), "Order identity changed across disk reload");
                    }
                    helper.succeed();
                } catch (IOException failure) { throw new IllegalStateException(failure); }
            }
        },
        WORK_NAVIGATION_BUDGET("work_navigation_budget", 400) {
            @Override void run(GameTestHelper helper) {
                var controller = createController(helper);
                for (int x = 0; x < 24; x++) for (int z = 0; z < 20; z++) helper.setBlock(x, 1, z, Blocks.STONE);
                var searches = new ArrayList<GroupControlNavigation.Search>();
                var workers = new ArrayList<Mob>();
                var controls = new ArrayList<ControlHandle>();
                for (int i = 0; i < 16; i++) {
                    var worker = helper.spawn(EntityTypes.VILLAGER, 1 + i % 4, 2, 1 + i / 4);
                    // GameTest can evaluate before the first physics tick; these feet are on the test floor.
                    worker.setOnGround(true);
                    controls.add(MentalControlApi.apply(ControlRequest.permanent(controller, worker, SOURCE, 1000,
                            new ControlDirective.TakeoverAi())));
                    workers.add(worker);
                    searches.add(GroupControlNavigation.workSearch(worker, helper.absolutePos(new BlockPos(16, 1, 2 + i))));
                }
                var completed = new HashSet<Integer>();
                var deferred = new AtomicInteger();
                var warmup = new AtomicInteger();
                helper.onEachTick(() -> {
                    if (warmup.incrementAndGet() <= 5) return;
                    for (int i = 0; i < searches.size(); i++) {
                        if (completed.contains(i)) continue;
                        var result = searches.get(i).poll();
                        if (result.status() == GroupControlNavigation.Status.DEFERRED) { deferred.incrementAndGet(); continue; }
                        helper.assertTrue(result.status() == GroupControlNavigation.Status.READY,
                                "Reachable work position failed: " + result.status() + " worker=" + i
                                        + " pos=" + workers.get(i).position() + " grounded=" + workers.get(i).onGround());
                        helper.assertTrue(GroupControlNavigation.takePreparedPath(workers.get(i), Objects.requireNonNull(result.position())) == result.path(),
                                "Standing-position path must be reused by its worker");
                        helper.assertTrue(GroupControlNavigation.takePreparedPath(workers.get(i), result.position()) == null,
                                "Mutable path must be transferred exactly once");
                        searches.get(i).close();
                        completed.add(i);
                    }
                    var used = WorkScheduling.budget(helper.getLevel()).metrics().used();
                    helper.assertTrue(used[WorkBudget.Operation.PATH.ordinal()] <= 4, "Per-level path budget exceeded");
                    if (completed.size() == searches.size()) {
                        helper.assertTrue(deferred.get() > 0, "Batch must exercise queued navigation");
                        controls.forEach(ControlHandle::close);
                        helper.getLevel().getServer().getPlayerList().remove(controller);
                        helper.succeed();
                    }
                });
            }
        },
        WORK_OFFLINE_CARGO("work_offline_cargo", 100) {
            @Override void run(GameTestHelper helper) {
                var server = helper.getLevel().getServer();
                var controller = createController(helper);
                var ownerId = controller.getUUID();
                var worker = UUID.randomUUID();
                var pos = helper.absolutePos(BlockPos.ZERO);
                var cargo = new ItemStack(Items.DIAMOND, 7);
                var entry = new WorkOrderData.Entry(ownerId.toString(), worker.toString(), SOURCE,
                        helper.getLevel().dimension().identifier(), pos, pos, WorkSettings.defaults(), 100, false, List.of(cargo));
                cargo.setCount(0);
                var data = WorkOrderData.get(server);
                data.put(entry);
                server.getPlayerList().remove(controller);
                GroupControlApi.cancelWork(server, ownerId, Set.of(worker));
                var saved = data.selected(ownerId, List.of(worker));
                helper.assertValueEqual(saved.size(), 1, "Offline cancellation discarded the cargo record");
                helper.assertTrue(saved.getFirst().returning(), "Cancelled work must not resume production");
                helper.assertValueEqual(saved.getFirst().cargo().getFirst().getCount(), 7, "Cargo snapshot aliased mutable input");
                var ops = helper.getLevel().registryAccess().createSerializationContext(JsonOps.INSTANCE);
                var restored = WorkOrderData.CODEC.parse(ops, WorkOrderData.CODEC.encodeStart(ops, data).getOrThrow()).getOrThrow();
                helper.assertValueEqual(restored.selected(ownerId, List.of(worker)).getFirst().cargo().getFirst().getCount(), 7,
                        "Pending return did not survive encoding");
                data.remove(saved.getFirst().key());
                helper.succeed();
            }
        },
        WORK_LOGISTICS_BUDGET("work_logistics_budget", 100) {
            @Override void run(GameTestHelper helper) {
                var container = new SimpleContainer(100);
                for (int i = 0; i < 99; i++) container.setItem(i, new ItemStack(Items.STONE, 64));
                var cargo = new ItemStack(Items.DIAMOND, 31);
                var budget = new WorkBudget(() -> 0, 100);
                int slot = 0;
                for (int tick = 0; tick < 7; tick++) {
                    budget.beginTick(tick);
                    var result = WorkInventoryTransfer.insert(container, cargo, slot, 16, budget);
                    helper.assertTrue(result.visited() <= 16, "A logistics slice exceeded its slot budget");
                    slot = result.nextSlot();
                }
                helper.assertTrue(cargo.isEmpty(), "Cursor never reached the final empty slot");
                helper.assertValueEqual(container.getItem(99).getCount(), 31, "Insertion duplicated or lost cargo");
                helper.succeed();
            }
        },
        WORK_ENDURANCE("work_endurance", 72500) {
            @Override void run(GameTestHelper helper) {
                var controller = createController(helper);
                var workers = new ArrayList<LivingEntity>();
                for (int x = 0; x < 10; x++) for (int z = 0; z < 10; z++) helper.setBlock(x, 1, z, Blocks.STONE);
                for (int i = 0; i < 64; i++) {
                    var worker = helper.spawn(EntityTypes.VILLAGER, i % 8 + 1, 2, i / 8 + 1);
                    workers.add(worker);
                }
                var region = new BlockWorkRegion(helper.getLevel().dimension().identifier(),
                        helper.absolutePos(new BlockPos(0, 2, 0)), helper.absolutePos(new BlockPos(9, 2, 9)));
                var result = GroupControlApi.dispatch(new GroupControlRequest(controller, SOURCE, workers,
                        new GroupControlCommand.Work(region, WorkSettings.defaults()), 1000));
                helper.assertValueEqual(result.applied(), 64, "All workers accepted");
                helper.runAtTickTime(72000, () -> {
                    for (var worker : workers) helper.assertTrue(MentalControlApi.hasAiTakeover(worker),
                            "Worker lost control within one simulated hour: " + worker.getUUID());
                    GroupControlApi.cancelWork(helper.getLevel().getServer(), controller.getUUID(),
                            workers.stream().map(LivingEntity::getUUID).collect(Collectors.toSet()));
                    helper.getLevel().getServer().getPlayerList().remove(controller);
                    helper.succeed();
                });
            }
        },
        WORK_PLANTING("work_planting", 100) {
            @Override void run(GameTestHelper helper) {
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
                helper.runAtTickTime(60, () -> {
                    helper.assertTrue(helper.getLevel().getBlockState(cropPos).is(Blocks.WHEAT), "Worker did not plant supplied seed");
                    GroupControlRuntime.cancelWork(
                            helper.getLevel().getServer(), controller.getUUID(), Set.of(worker.getUUID()));
                    var remaining = chest.countItem(Items.WHEAT_SEEDS)
                            + controller.getInventory().countItem(Items.WHEAT_SEEDS);
                    helper.assertValueEqual(remaining, 15, "Planting must consume exactly one seed");
                    helper.assertTrue(worker.getMainHandItem().isEmpty(), "Virtual tools must not occupy equipment slots");
                    helper.getLevel().getServer().getPlayerList().remove(controller);
                    helper.succeed();
                });
            }
        },
        WORK_MINING("work_mining", 100) {
            @Override void run(GameTestHelper helper) {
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
            @Override void run(GameTestHelper helper) {
                prepareArena(helper);
                var controller = createController(helper);
                var worker = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
                var min = helper.absolutePos(new BlockPos(4, 2, 1));
                var max = helper.absolutePos(new BlockPos(7, 8, 4));
                for (var block : BlockPos.betweenClosed(min, max)) helper.getLevel().setBlock(block, Blocks.DIRT.defaultBlockState(), 3);
                var region = new BlockWorkRegion(helper.getLevel().dimension().identifier(), min, max);
                var settings = new WorkSettings(WorkSettings.Mode.MINING, false, true, false, false,
                        List.of("minecraft:dirt"), Optional.empty(), Optional.empty());
                GroupControlApi.dispatch(new GroupControlRequest(controller, SOURCE, List.of(worker),
                        new GroupControlCommand.Work(region, settings), 1000));
                helper.runAtTickTime(1450, () -> {
                    for (var block : BlockPos.betweenClosed(min, max)) helper.assertTrue(helper.getLevel().getBlockState(block).isAir(),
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
            @Override void run(GameTestHelper helper) {
                var controller = createController(helper);
                for (int x = 0; x <= 28; x++) for (int z = 0; z <= 18; z++) helper.setBlock(x, 1, z, Blocks.STONE);
                var workers = new ArrayList<LivingEntity>();
                for (int i = 0; i < 64; i++) {
                    int row = i / 8 + 1;
                    LivingEntity worker = i < 4 ? helper.spawn(EntityTypes.RAVAGER, i % 8 + 1, 2, row)
                            : helper.spawn(EntityTypes.CREEPER, i % 8 + 1, 2, row);
                    workers.add(worker);
                }
                var min = helper.absolutePos(new BlockPos(11, 2, 1));
                var max = min.offset(15, 15, 15);
                for (var block : BlockPos.betweenClosed(min, max)) helper.getLevel().setBlock(block, Blocks.DIRT.defaultBlockState(), 3);
                var marker = min.west();
                helper.getLevel().setBlock(marker, Blocks.DIRT.defaultBlockState(), 3);
                var region = new BlockWorkRegion(helper.getLevel().dimension().identifier(), min, max);
                var settings = new WorkSettings(WorkSettings.Mode.MINING, false, true, false, false,
                        List.of("minecraft:dirt"), Optional.empty(), Optional.empty(), WorkSettings.MiningReach.AREA);
                var result = GroupControlApi.dispatch(new GroupControlRequest(controller, SOURCE, workers,
                        new GroupControlCommand.Work(region, settings), 1000));
                helper.assertValueEqual(result.applied(), 64, "All workers must accept area excavation");
                helper.succeedWhen(() -> {
                    for (var block : BlockPos.betweenClosed(min, max)) helper.assertTrue(helper.getLevel().getBlockState(block).isAir(),
                            "Maximum-size excavation left a block at " + block);
                    var spilled = helper.getLevel().getEntitiesOfClass(ItemEntity.class,
                            controller.getBoundingBox().inflate(10), entity -> entity.getItem().is(Items.DIRT))
                            .stream().mapToInt(entity -> entity.getItem().getCount()).sum();
                    helper.assertValueEqual(controller.getInventory().countItem(Items.DIRT) + spilled,
                            4096, "Shared targets and drops must be processed exactly once");
                    helper.assertTrue(helper.getLevel().getBlockState(marker).is(Blocks.DIRT), "Area work escaped the selected bounds");
                    for (var worker : workers) helper.assertFalse(MentalControlApi.hasAiTakeover(worker), "Finished group retained AI lease");
                    helper.getLevel().getServer().getPlayerList().remove(controller);
                });
            }
        },
        WORK_REACH_POLICY("work_reach_policy", 250) {
            @Override void run(GameTestHelper helper) {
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
            @Override void run(GameTestHelper helper) {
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
            @Override void run(GameTestHelper helper) {
                prepareArena(helper);
                var controller = createController(helper);
                var worker = helper.spawn(EntityTypes.ZOMBIE, 2, 2, 1);
                for (var slot : EquipmentSlot.values()) worker.setItemSlot(slot, ItemStack.EMPTY);
                var armor = requireAttribute(worker, Attributes.ARMOR);
                var attack = requireAttribute(worker, Attributes.ATTACK_DAMAGE);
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
                    if (armorModifier == null) throw helper.assertionException(Component.literal("Missing virtual armor modifier"));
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
            @Override void run(GameTestHelper helper) {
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
            @Override void run(GameTestHelper helper) {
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
                var relation = impression(controller, subject);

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
                var controller = createController(helper);
                var allay = helper.spawn(EntityTypes.ALLAY, 3, 2, 1);
                allay.setPersistenceRequired();
                var chunk = allay.chunkPosition();
                var owned = helper.getLevel().setChunkForced(chunk.x(), chunk.z(), true);
                var relation = impression(controller, allay);
                var initialPosition = allay.position();
                var result = ImpressionRidingManager.requestMount(controller, allay);
                helper.assertValueEqual(
                        result,
                        ImpressionRidingManager.MountResult.PENDING,
                        "Impression riding request"
                );

                helper.runAtTickTime(3L, () ->
                        helper.assertTrue(controller.getVehicle() == allay,
                                "Controller did not mount the impression target after releasing Shift"));
                for (long tick = 4; tick < 25; tick++) {
                    helper.runAtTickTime(tick, () -> {
                        controller.setYRot(0.0f);
                        controller.setXRot(-30.0f);
                        controller.setLastClientInput(new Input(true, false, false, false, false, false, true));
                    });
                }
                helper.runAtTickTime(25L, () -> {
                    if (owned) helper.getLevel().setChunkForced(chunk.x(), chunk.z(), false);
                    helper.assertTrue(allay.position().distanceToSqr(initialPosition) > 1.0,
                            "Rider input did not move the impression target: initial="
                                    + initialPosition + ", current=" + allay.position()
                                    + ", velocity=" + allay.getDeltaMovement()
                                    + ", vehicle=" + controller.getVehicle()
                                    + ", direct=" + MentalControlApi.inspect(
                                    allay, ControlCapability.DIRECT_CONTROL).orElse(null));
                    helper.assertTrue(allay.getY() > initialPosition.y + 0.25,
                            "Flying impression target did not follow upward rider view input");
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
                subject.getAbilities().mayfly = true;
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
                    controller.setYRot(0.0f);
                    controller.setXRot(-30.0f);
                    controller.setLastClientInput(new Input(
                            true, false, false, false, false, false, true
                    ));
                });
                helper.runAtTickTime(25L, () -> {
                    helper.assertTrue(subject.position().distanceToSqr(initialPosition) > 1.0,
                            "Rider input did not move the impressed player");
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
                var controller = createController(helper, GameType.SURVIVAL);
                var subject = createController(helper, GameType.SURVIVAL);
                var subjectPosition = helper.absoluteVec(Vec3.atBottomCenterOf(
                        new BlockPos(3, 2, 1)
                ));
                subject.snapTo(subjectPosition.x, subjectPosition.y, subjectPosition.z, 0.0f, 0.0f);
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
                cow.setInvulnerable(true);
                var handle = forceTargetPermanently(controller, zombie, cow);

                helper.runAtTickTime(170L, () -> {
                    helper.assertFalse(handle.isClosed(), "Permanent target lease expired without explicit release");
                    helper.assertTrue(
                            MentalControlRuntime.getForcedTarget(zombie) == cow,
                            "Permanent forced target was not maintained"
                    );
                    cow.setInvulnerable(false);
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
                var controller = createController(helper);
                var target = helper.spawn(EntityTypes.ZOMBIE, 1, 2, 3);
                target.setPersistenceRequired();
                controller.snapTo(controller.getX(), controller.getY(), controller.getZ(), 0.0f, 0.0f);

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
                    var attackTarget = Objects.requireNonNullElse(
                            zombie.getBrain().getMemoryInternal(MemoryModuleType.ATTACK_TARGET), Optional.empty());
                    helper.assertTrue(attackTarget.isEmpty(),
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
                controller.setInvulnerable(true);
                var guardian = helper.spawn(EntityTypes.ZOMBIE, 3, 2, 1);
                var threat = helper.spawn(EntityTypes.SKELETON, 6, 2, 1);
                guardian.setPersistenceRequired();
                threat.setPersistenceRequired();
                threat.setInvulnerable(true);
                var threatHandle = forceTarget(controller, threat, controller, 40L);
                var handle = MentalControlApi.apply(ControlRequest.permanent(
                        controller,
                        guardian,
                        SOURCE,
                        100,
                        new ControlDirective.Guard(new ControlDestination.Entity(controller.getUUID()))
                ));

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
                    threat.setInvulnerable(false);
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
                var zombie = helper.spawn(EntityTypes.ZOMBIE, 1, 2, 1);
                var villager = helper.spawn(EntityTypes.VILLAGER, 8, 2, 1);
                zombie.setPersistenceRequired();
                villager.setPersistenceRequired();
                var handle = freeze(controller, zombie);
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
                            "Zombie could not create a path after freeze expiry"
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
                var second = MentalPerceptionRuntime.apply(
                        controller,
                        zombie,
                        cow,
                        AcademyCraft.academy("gametest_mental_perception_secondary"),
                        100,
                        Long.MAX_VALUE
                );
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
                    forced[0] = forceTarget(controller, zombie, cow, 20L);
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
                var skeletonRelation = impression(controller, skeleton);
                var forcedTarget = forceTarget(controller, zombie, skeleton, 30L);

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
                villager.setInvulnerable(true);
                selfAggressor.setInvulnerable(true);
                controllerAggressor.setInvulnerable(true);
                targetingAggressor.setInvulnerable(true);
                selfAggressor.setNoAi(true);
                controllerAggressor.setNoAi(true);
                targetingAggressor.setNoAi(true);

                var relation = impression(controller, guardian);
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
                    controllerTarget[0] = forceTarget(
                            controller,
                            targetingAggressor,
                            controller,
                            20L
                    );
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
                    explicitTarget[0] = forceTarget(controller, guardian, villager, 40L);
                    newerGuardTarget[0] = impressionGuardTarget(controller, guardian, controllerAggressor);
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
                    villager.setInvulnerable(false);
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
                    villager.setInvulnerable(true);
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
                outsider.setInvulnerable(true);
                aggressor.setInvulnerable(true);
                outsider.setNoAi(true);
                aggressor.setNoAi(true);

                var neutralRelation = impression(controller, neutral);
                var brainRelation = impression(controller, brainMob);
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

                helper.startSequence().thenWaitUntil(() -> {
                    var angerTarget = neutral.getPersistentAngerTarget();
                    helper.assertTrue(
                            angerTarget != null && angerTarget.matches(aggressor),
                            "Authorized retaliation did not become persistent anger"
                    );
                }).thenExecute(() -> {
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
                    handles[i] = moveTo(controller, subjects[i], destinations[i]);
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
                var destination = helper.absoluteVec(new Vec3(8.5, 20.0, 1.5));
                var moveHandle = new ControlHandle[1];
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
                    moveHandle[0] = moveTo(controller, dragon, destination);
                });
                helper.runAtTickTime(360L, () -> {
                    helper.assertTrue(moveHandle[0] != null && moveHandle[0].isClosed(),
                            "Dragon move-to lease remained active: closestDistanceSqr="
                                    + closestDistanceSqr[0] + ", failure="
                                    + (moveHandle[0] == null ? null
                                    : moveHandle[0].failureReason().orElse(null))
                                    + ", alive=" + dragon.isAlive()
                                    + ", noAi=" + dragon.isNoAi()
                                    + ", phase=" + dragon.getPhaseManager().getCurrentPhase().getPhase()
                                    + ", movement=" + dragon.getDeltaMovement());
                    helper.assertTrue(moveHandle[0].failureReason().isEmpty(),
                            "Dragon movement failed: " + moveHandle[0].failureReason().orElse(null));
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
                    helper.runAtTickTime(370L, () -> {
                        var delta = cow.getEyePosition().subtract(dragon.getEyePosition());
                        var expectedYaw = (float) (Mth.atan2(delta.z, delta.x) * 180.0 / Mth.PI) - 90.0F;
                        helper.assertTrue(Mth.degreesDifferenceAbs(
                                        dragon.getYRot(), expectedYaw) <= 5.0F,
                                "Dragon view control was overwritten by its phase AI");
                        viewHandle.close();
                        moveHandle[0].close();
                        helper.getLevel().getServer().getPlayerList().remove(controller);
                        helper.succeed();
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
        private static final MapCodec<MentaloutTestInstance> CODEC = RecordCodecBuilder.mapCodec(instance ->
                instance.group(
                        Scenario.CODEC.fieldOf("scenario").forGetter(test -> test.scenario),
                        TestData.CODEC.forGetter(MentaloutTestInstance::info)
                ).apply(instance, MentaloutTestInstance::new)
        );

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
