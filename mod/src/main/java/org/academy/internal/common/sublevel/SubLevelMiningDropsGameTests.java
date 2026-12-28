package org.academy.internal.common.sublevel;

import java.util.Collection;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.gametest.framework.GameTestGenerator;
import org.academy.api.common.gametest.GameTestData;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.BlockEvent.BreakEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.structure.SpaceBlockRef;
import org.academy.api.common.structure.StructureBlockData;
import org.academy.api.common.structure.StructureHit;
import org.academy.api.common.structure.StructureInteractionController;
import org.academy.api.common.structure.StructurePose;
import org.academy.api.common.structure.StructureRef;
import org.academy.internal.common.structure.space.NativeStructureBreakDrops;
import org.academy.internal.common.structure.space.NativeStructureDimensions;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

@GameTestHolder("academy")
public final class SubLevelMiningDropsGameTests {
    private static final ResourceLocation TYPE = AcademyCraft.academy("sublevel_mining_drops_function");

    private SubLevelMiningDropsGameTests() {
    }

    @GameTestGenerator
    public static Collection<TestFunction> gameTests() {
        return GameTestData.suite(SubLevelMiningDropsGameTests::registerTests);
    }

    private static void registerTests(GameTestData.Suite event) {
        var environment = event.registerEnvironment(TYPE);
        event.registerTest(AcademyCraft.academy("sublevel_mining_drops"),
                new Instance(GameTestData.of(environment, ResourceLocation.withDefaultNamespace("empty"),
                        100, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static void verify(GameTestHelper helper) {
        var host = helper.getLevel();
        var storage = host.getServer().getLevel(NativeStructureDimensions.PLOT_KEY);
        if (storage == null) {
            throw new GameTestAssertException("The real shared plot dimension must be loaded");
        }
        var profile = new GameProfile(UUID.randomUUID(), "mining-drops");
        var player = new ServerPlayer(host.getServer(), host, profile,
                CommonListenerCookie.createInitial(profile, false).clientInformation());
        player.getAbilities().instabuild = false;
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_PICKAXE));
        var plotStorage = new PlotStorage(storage, new PlotLayout(1, 200_000, 200_000, 1));
        var lease = plotStorage.allocate().orElseThrow();
        try {
            var origin = plotStorage.worldPosition(lease.plot(), BlockPos.ZERO);
            var local = new BlockPos(8, 8, 8);
            var position = plotStorage.worldPosition(lease.plot(), local);
            var world = helper.absoluteVec(new Vec3(5.5, 4.5, 5.5));
            var pose = StructurePose.identity(world.subtract(Vec3.atCenterOf(local)));
            var reference = new StructureRef(UUID.randomUUID(), host.dimension().location(),
                    SubLevelStructureRefs.BACKEND, 0);
            var hit = new StructureHit(new SpaceBlockRef(reference, local), UUID.randomUUID(), 0, pose,
                    Direction.UP, Vec3.atCenterOf(local), world, false);
            var storageBounds = new AABB(origin.getX(), storage.getMinBuildHeight(), origin.getZ(),
                    origin.getX() + 32, (storage.getMaxBuildHeight() - 1) + 1.0, origin.getZ() + 32);
            for (var around : BlockPos.betweenClosed(BlockPos.containing(world).offset(-3, 0, -3),
                    BlockPos.containing(world).offset(3, 0, 3))) host.getChunkAt(around);
            var search = new AABB(world, world).inflate(3);
            for (var block : List.of(Blocks.IRON_BLOCK, Blocks.GOLD_BLOCK, Blocks.GLASS, Blocks.OBSIDIAN,
                    Blocks.DIAMOND_BLOCK, Blocks.DIRT, Blocks.OAK_LEAVES)) {
                helper.assertTrue(SubLevelMiningRules.canMine(player, storage, position,
                                block.defaultBlockState(), null), "Captured " + block + " must be mineable");
            }
            helper.assertTrue(!SubLevelMiningRules.canMine(player, storage, position,
                            Blocks.BEDROCK.defaultBlockState(), null),
                    "Survival must respect vanilla unbreakable hardness");
            player.getAbilities().instabuild = true;
            helper.assertTrue(SubLevelMiningRules.canMine(player, storage, position,
                            Blocks.BEDROCK.defaultBlockState(), null),
                    "Creative must be allowed to remove a captured unbreakable block");
            player.getAbilities().instabuild = false;
            for (int mode = 0; mode < 3; mode++) {
                final int scenario = mode;
                var state = Blocks.IRON_BLOCK.defaultBlockState();
                storage.setBlock(position, state, SubLevelCaptureService.TRANSACTION_FLAGS);
                int[] count = {0};
                @Nullable ItemEntity[] replacement = {null};
                Consumer<BlockDropsEvent> listener = event -> {
                    if (event.getLevel() != storage || !event.getPos().equals(position)) return;
                    count[0]++;
                    helper.assertTrue(event.getState() == state && event.getBreaker() == player
                                    && event.getTool().is(Items.IRON_PICKAXE),
                            "Global event must carry actual plot coordinates, block, breaker and tool");
                    helper.assertTrue(event.getDrops().size() == 1
                                    && event.getDrops().getFirst().getItem().is(Items.IRON_BLOCK),
                            "Vanilla iron loot must reach the event before spawning");
                    if (scenario == 1) event.setCanceled(true);
                    if (scenario == 2) {
                        event.getDrops().clear();
                        replacement[0] = new ItemEntity(storage, position.getX() + 0.5,
                                position.getY() + 0.5, position.getZ() + 0.5,
                                new ItemStack(Items.DIAMOND, 3));
                        event.getDrops().add(replacement[0]);
                        event.setDroppedExperience(7);
                    }
                };
                NeoForge.EVENT_BUS.addListener(listener);
                try (var drops = NativeStructureBreakDrops.open(host, storage, hit,
                        new StructureBlockData(state), null, origin, storageBounds)) {
                    storage.setBlock(position, Blocks.AIR.defaultBlockState(),
                            SubLevelCaptureService.TRANSACTION_FLAGS);
                    state.getBlock().playerDestroy(storage, player, position, state, null,
                            player.getMainHandItem().copy());
                    helper.assertTrue(count[0] == 1, "One removal must dispatch exactly one global drop event");
                    drops.publish();
                    var items = host.getEntitiesOfClass(ItemEntity.class, search, entity -> !entity.isRemoved());
                    var orbs = host.getEntitiesOfClass(ExperienceOrb.class, search, entity -> !entity.isRemoved());
                    helper.assertTrue(items.size() == (scenario == 1 ? 0 : 1),
                            "Cancellation and replacement must determine final host drops");
                    if (scenario == 0) helper.assertTrue(items.getFirst().getItem().is(Items.IRON_BLOCK),
                            "Default iron loot must appear in the visible host");
                    if (scenario == 2) {
                        helper.assertTrue(items.getFirst() == replacement[0]
                                        && items.getFirst().getItem().getCount() == 3,
                                "Preserve the event's replacement entity and stack without duplicate spawning");
                        helper.assertTrue(orbs.stream().mapToInt(ExperienceOrb::getValue).sum() == 7,
                                "The event's modified experience must appear once in the host");
                        helper.assertTrue(replacement[0].position().distanceToSqr(world) < 0.001,
                                "Plot origin must be subtracted before applying the structure pose");
                    } else helper.assertTrue(orbs.isEmpty(), "Default/canceled iron drops must not invent XP");
                    items.forEach(ItemEntity::discard);
                    orbs.forEach(ExperienceOrb::discard);
                    helper.assertTrue(storage.getEntitiesOfClass(ItemEntity.class, new AABB(position).inflate(2)).isEmpty(),
                            "Mining must not leave unreachable plot item entities");
                } finally {
                    NeoForge.EVENT_BUS.unregister(listener);
                    storage.setBlock(position, Blocks.AIR.defaultBlockState(),
                            SubLevelCaptureService.TRANSACTION_FLAGS);
                }
            }
        } finally {
            plotStorage.release(lease);
        }
        verifyDetachedContents(helper, player);
        verifyParkedChests(helper, player);
        helper.succeed();
    }

    private static void verifyDetachedContents(GameTestHelper helper, ServerPlayer player) {
        var runtime = SubLevelServer.runtime(helper.getLevel()).orElseThrow();
        var id = SubLevelId.random();
        var pose = StructurePose.identity(helper.absoluteVec(new Vec3(5, 5, 5)));
        var subLevel = runtime.createStaged(id, new AABB(0, 0, 0, 6, 1, 1), pose).orElseThrow();
        var storage = runtime.storage();
        var level = storage.level();
        var origin = storage.worldPosition(subLevel.plot(), BlockPos.ZERO);
        var farGrass = new BlockPos(3, 0, 0);
        var protectedGrass = new BlockPos(5, 0, 0);
        var protectedPosition = storage.worldPosition(subLevel.plot(), protectedGrass);
        var state = Blocks.IRON_BLOCK.defaultBlockState();
        var activation = SubLevelActivationRegistry.activation(id);
        var reference = SubLevelStructureRefs.of(subLevel, helper.getLevel().dimension().location(),
                activation.generation());
        var hit = new StructureHit(new SpaceBlockRef(reference, BlockPos.ZERO), activation.runtimeId(),
                0, pose, Direction.UP, new Vec3(0.5, 0.5, 0.5),
                pose.localToWorldPoint(new Vec3(0.5, 0.5, 0.5)), false);
        var bounds = new AABB(origin.getX(), level.getMinBuildHeight(), origin.getZ(),
                origin.getX() + 32, (level.getMaxBuildHeight() - 1) + 1.0, origin.getZ() + 32);
        int[] grassEvents = {0};
        Consumer<BreakEvent> protection = event -> {
            if (event.getLevel() == level && event.getPos().equals(protectedPosition)) event.setCanceled(true);
        };
        Consumer<BlockDropsEvent> drops = event -> {
            if (event.getLevel() == level && event.getState().is(Blocks.SHORT_GRASS)
                    && (event.getPos().equals(storage.worldPosition(subLevel.plot(), farGrass))
                    || event.getPos().equals(protectedPosition))) grassEvents[0]++;
        };
        NeoForge.EVENT_BUS.addListener(protection);
        NeoForge.EVENT_BUS.addListener(drops);
        try {
            for (var local : List.of(farGrass, protectedGrass)) {
                var center = BlockPos.containing(pose.localToWorldPoint(Vec3.atCenterOf(local)));
                for (var cell : BlockPos.betweenClosed(center.offset(-2, 0, -2), center.offset(2, 0, 2))) {
                    helper.getLevel().getChunkAt(cell);
                }
            }
            storage.setBlock(subLevel.plot(), BlockPos.ZERO, state, SubLevelCaptureService.TRANSACTION_FLAGS);
            storage.setBlock(subLevel.plot(), farGrass, Blocks.SHORT_GRASS.defaultBlockState(),
                    SubLevelCaptureService.TRANSACTION_FLAGS);
            storage.setBlock(subLevel.plot(), protectedGrass, Blocks.SHORT_GRASS.defaultBlockState(),
                    SubLevelCaptureService.TRANSACTION_FLAGS);

            storage.setBlock(subLevel.plot(), BlockPos.ZERO, Blocks.AIR.defaultBlockState(),
                    SubLevelCaptureService.TRANSACTION_FLAGS);
            try (var scope = NativeStructureBreakDrops.open(helper.getLevel(), level, hit,
                    new StructureBlockData(state), null, origin, bounds)) {
                SubLevelDetachedContents.dropIfMassless(runtime, subLevel, player);
                scope.publish();
            }
            helper.assertTrue(storage.blockState(subLevel.plot(), farGrass).isAir() && grassEvents[0] == 1,
                    "A nonadjacent grass cell must use the global drop path after the final solid disappears");
            helper.assertTrue(storage.blockState(subLevel.plot(), protectedGrass).is(Blocks.SHORT_GRASS),
                    "A protected decoration must survive the cleanup");
            runtime.refreshGeometry(id);
            helper.assertTrue(subLevel.state() == SubLevelState.SLEEPING
                            && !runtime.universe().contains(id) && SubLevelQueries.resolve(
                            helper.getLevel().getServer(), reference).isPresent(),
                    "Protected leftovers must stay addressable without a manufactured collision body");
            NeoForge.EVENT_BUS.unregister(protection);
            try (var scope = NativeStructureBreakDrops.open(helper.getLevel(), level, hit,
                    new StructureBlockData(state), null, origin, bounds)) {
                SubLevelDetachedContents.dropIfMassless(runtime, subLevel, player);
                scope.publish();
            }
            helper.assertTrue(storage.blockState(subLevel.plot(), protectedGrass).isAir() && grassEvents[0] == 2,
                    "After permission changes, the retained cell must be removable exactly once");
        } finally {
            NeoForge.EVENT_BUS.unregister(protection);
            NeoForge.EVENT_BUS.unregister(drops);
            runtime.remove(id);
        }
    }

    private static void verifyParkedChests(GameTestHelper helper, ServerPlayer player) {
        var host = helper.getLevel();
        var server = host.getServer();
        var runtime = SubLevelServer.runtime(host).orElseThrow();
        var id = SubLevelId.random();
        var pose = StructurePose.identity(helper.absoluteVec(new Vec3(5, 6, 8)));
        var subLevel = runtime.createStaged(id, new AABB(0, 0, 0, 3, 1, 1), pose).orElseThrow();
        var storage = runtime.storage();
        var controller = new SubLevelInteractionController();
        var connection = new Connection(PacketFlow.SERVERBOUND);
        var channel = GameTestData.connect(connection);
        try {
            new ServerGamePacketListenerImpl(server, connection, player,
                    CommonListenerCookie.createInitial(player.getGameProfile(), false));
            storage.setBlock(subLevel.plot(), BlockPos.ZERO.east(), Blocks.STONE.defaultBlockState(),
                    SubLevelCaptureService.TRANSACTION_FLAGS);
            for (var local : List.of(BlockPos.ZERO, BlockPos.ZERO.east(2))) {
                storage.setBlock(subLevel.plot(), local, Blocks.CHEST.defaultBlockState(),
                        SubLevelCaptureService.TRANSACTION_FLAGS);
                var chest = (ChestBlockEntity) storage.blockEntity(subLevel.plot(), local);
                if (chest == null) {
                    throw new GameTestAssertException("The plot must retain a real chest");
                }
                chest.setItem(0, new ItemStack(Items.DIAMOND, 3));
            }
            runtime.deactivate(id);
            runtime.refreshGeometry(id);
            var activation = SubLevelActivationRegistry.activation(id);
            var reference = SubLevelStructureRefs.of(subLevel, host.dimension().location(), activation.generation());
            helper.assertTrue(SubLevelQueries.resolve(server, reference).isEmpty(),
                    "Parked structures must stay outside physics queries");
            for (var mode : List.of(GameType.CREATIVE, GameType.SURVIVAL)) {
                var local = mode == GameType.CREATIVE ? BlockPos.ZERO : BlockPos.ZERO.east(2);
                var center = pose.localToWorldPoint(Vec3.atCenterOf(local));
                host.getChunkAt(BlockPos.containing(center));
                player.setGameMode(mode);
                player.moveTo(center.x, center.y - 1.5, center.z - 3, 0, 0);
                player.setOnGround(true);
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                var point = Vec3.atCenterOf(local).add(0, 0, -0.4375);
                var hit = new StructureHit(new SpaceBlockRef(reference, local), activation.runtimeId(),
                        subLevel.geometryRevision(), pose, Direction.NORTH, point, pose.localToWorldPoint(point), false);
                var use = controller.use(player, new StructureInteractionController.ActionRequest(
                        controller.nextRequestId(), hit, InteractionHand.MAIN_HAND));
                helper.assertTrue(use.status() == StructureInteractionController.ActionStatus.APPLIED
                                && player.containerMenu instanceof ChestMenu menu && menu.stillValid(player)
                                && menu.getSlot(0).getItem().is(Items.DIAMOND) && menu.getSlot(0).getItem().getCount() == 3,
                        "A parked chest must open with its original inventory in " + mode + ": " + use.detail());
                player.closeContainer();
                if (mode == GameType.SURVIVAL) player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_AXE));
                var start = controller.mine(player, new StructureInteractionController.MiningRequest(
                        controller.nextRequestId(), StructureInteractionController.MiningAction.START, hit));
                if (mode == GameType.CREATIVE) {
                    helper.assertTrue(start.status() == StructureInteractionController.MiningStatus.COMPLETED,
                            "A single creative press must break the chest immediately: " + start.detail());
                } else {
                    helper.assertTrue(start.status() == StructureInteractionController.MiningStatus.STARTED,
                            "Survival must start mining the chest: " + start.detail());
                    for (int tick = 0; tick < 20 && !storage.blockState(subLevel.plot(), local).isAir(); tick++) {
                        controller.tick(server, SubLevelServer.MINING_FEEDBACK);
                    }
                }
                helper.assertTrue(storage.blockState(subLevel.plot(), local).isAir()
                                && runtime.view(id).getBlockState(local).isAir()
                                && subLevel.state() == SubLevelState.INACTIVE && !runtime.universe().contains(id),
                        "Mining must update the parked projection without starting physics in " + mode);
                var drops = host.getEntitiesOfClass(ItemEntity.class, new AABB(center, center).inflate(1.5),
                        item -> !item.isRemoved() && (item.getItem().is(Items.DIAMOND) || item.getItem().is(Items.CHEST)));
                helper.assertTrue(drops.stream().filter(item -> item.getItem().is(Items.DIAMOND))
                                .mapToInt(item -> item.getItem().getCount()).sum() == 3
                                && drops.stream().filter(item -> item.getItem().is(Items.CHEST)).count()
                                == (mode == GameType.CREATIVE ? 0 : 1),
                        "Chest inventory and block drops must reach the host exactly once in " + mode);
                drops.forEach(ItemEntity::discard);
            }
        } finally {
            controller.close(server, SubLevelServer.MINING_FEEDBACK);
            runtime.remove(id);
            channel.finishAndReleaseAll();
        }
    }

    private static final class Instance extends GameTestData.Instance {
        private Instance(GameTestData info) { super(info); }
        @Override public void run(GameTestHelper helper) { verify(helper); }
    }
}
