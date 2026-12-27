package org.academy.internal.server.time.gametest;

import java.util.Collection;
import net.neoforged.neoforge.gametest.GameTestHolder;
import org.academy.api.common.gametest.GameTestData;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.server.time.*;

import java.util.ArrayList;
import java.util.Set;

@GameTestHolder("academy")
public final class TemporalConcurrentBlockGameTests {
    private static final BlockPos LEFT = new BlockPos(1, 3, 3);
    private static final BlockPos MIDDLE = new BlockPos(3, 3, 3);
    private static final BlockPos RIGHT = new BlockPos(5, 3, 3);

    private TemporalConcurrentBlockGameTests() {}

    @GameTestGenerator
    public static Collection<TestFunction> gameTests() {
        return GameTestData.suite(TemporalConcurrentBlockGameTests::registerTests);
    }

    private static void registerTests(GameTestData.Suite event) {
        var environment = event.registerEnvironment(AcademyCraft.academy("time/concurrent_blocks"));
        var data = GameTestData.of(environment, ResourceLocation.withDefaultNamespace("empty"),
                40, 0, true, Rotation.NONE, false, 1, 1, false, 16);
        event.registerTest(AcademyCraft.academy("time_concurrent_blocks"), new Instance(data));
    }

    private static TemporalScope sphere(GameTestHelper helper, BlockPos pos) {
        return TemporalScope.sphere(helper.getLevel().dimension(), Vec3.atCenterOf(helper.absolutePos(pos)), 1.5);
    }

    private static ItemEntity breakDirt(GameTestHelper helper, BlockPos pos) {
        var level = helper.getLevel();
        var cell = helper.absolutePos(pos);
        helper.assertTrue(level.destroyBlock(cell, true), "Expected dirt to break");
        var drops = level.getEntities(EntityType.ITEM, new AABB(cell),
                item -> item.isAlive() && item.getItem().is(Items.DIRT));
        helper.assertValueEqual(drops.size(), 1, "Expected one original dirt drop");
        var item = drops.getFirst();
        item.setNoGravity(true);
        item.setDeltaMovement(Vec3.ZERO);
        return item;
    }

    private static void verify(GameTestHelper helper) {
        var level = helper.getLevel();
        var service = TemporalApi.get(level.getServer());
        helper.setBlock(LEFT, Blocks.DIRT);
        helper.setBlock(LEFT.north(), Blocks.DIRT);
        helper.setBlock(MIDDLE, Blocks.STONE);
        helper.setBlock(RIGHT, Blocks.DIRT);
        helper.setBlock(RIGHT.north(), Blocks.STONE);
        var tracks = new ArrayList<TemporalTimeline>();
        var drops = new ArrayList<ItemEntity>();
        Runnable cleanup = () -> {
            for (var track : tracks) track.close();
            for (var item : drops) if (item.isAlive()) item.discard();
        };
        helper.runAtTickTime(39, cleanup);
        var left = service.record(sphere(helper, LEFT), 16, TemporalTimeline.Profile.WORLD);
        tracks.add(left);
        var right = service.record(sphere(helper, RIGHT), 16, TemporalTimeline.Profile.WORLD);
        tracks.add(right);
        helper.startSequence()
                .thenExecuteAfter(1, () -> {
                    drops.add(breakDirt(helper, LEFT));
                    var claimed = breakDirt(helper, LEFT.north());
                    drops.add(claimed);

                    claimed.setPos(Vec3.atCenterOf(helper.absolutePos(MIDDLE.above())));
                    tracks.add(service.record(TemporalScope.entities(Set.of(claimed.getUUID())), 16));
                    claimed.setPos(Vec3.atCenterOf(helper.absolutePos(LEFT.above())));
                    drops.add(breakDirt(helper, RIGHT));
                    helper.setBlock(MIDDLE, Blocks.GOLD_BLOCK);
                })
                .thenExecuteAfter(1, () -> left.rewind(16, 4))
                .thenExecuteAfter(2, () -> {
                    helper.assertBlockPresent(Blocks.DIRT, LEFT);
                    helper.assertBlockPresent(Blocks.AIR, LEFT.north());
                    helper.assertBlockPresent(Blocks.AIR, RIGHT);
                    helper.assertTrue(drops.get(1).isAlive() && left.skippedChanges() > 0,
                            "Sphere reclaimed an item owned by a single-entity timeline");
                    helper.assertTrue(!drops.getFirst().isAlive() && drops.getLast().isAlive(),
                            "First rewind reclaimed the wrong drop");
                    helper.assertTrue(right.mode() == TemporalTimeline.Mode.RECORDING,
                            "Another journal was paused");
                    left.close();
                    tracks.getLast().close();
                    drops.get(1).discard();
                    helper.setBlock(LEFT, Blocks.IRON_BLOCK);
                    helper.setBlock(RIGHT.north(), Blocks.ANDESITE);
                })
                .thenExecuteAfter(1, () -> right.rewind(16, 4))
                .thenExecuteAfter(3, () -> {
                    helper.assertBlockPresent(Blocks.IRON_BLOCK, LEFT);
                    helper.assertBlockPresent(Blocks.GOLD_BLOCK, MIDDLE);
                    helper.assertBlockPresent(Blocks.DIRT, RIGHT);
                    helper.assertBlockPresent(Blocks.STONE, RIGHT.north());
                    helper.assertTrue(!drops.getLast().isAlive(), "Second rewind missed its drop");
                    right.close();
                    tracks.add(service.record(TemporalScope.dimension(level.dimension()), 16, TemporalTimeline.Profile.WORLD));
                })
                .thenExecuteAfter(1, () -> {
                    helper.setBlock(LEFT, Blocks.ANDESITE);
                    helper.setBlock(MIDDLE, Blocks.STONE);
                    drops.add(breakDirt(helper, RIGHT));
                })
                .thenExecuteAfter(1, () -> {
                    tracks.getLast().rewind(16, 4);
                    helper.assertTrue(service.effectiveScale(level, TemporalChannel.BLOCK_ENTITY) == 0,
                            "Dimension block hold missing");
                    helper.setBlock(MIDDLE, Blocks.IRON_BLOCK);
                    helper.setBlock(MIDDLE, Blocks.STONE);
                })
                .thenExecuteAfter(2, () -> {
                    try {
                        helper.assertBlockPresent(Blocks.IRON_BLOCK, LEFT);
                        helper.assertBlockPresent(Blocks.STONE, MIDDLE);
                        helper.assertBlockPresent(Blocks.DIRT, RIGHT);
                        helper.assertTrue(!drops.getLast().isAlive(), "Dimension rewind missed its drop");
                        helper.assertTrue(tracks.getLast().skippedChanges() > 0, "External edit was not protected");
                    } finally {
                        cleanup.run();
                    }
                    helper.assertTrue(service.effectiveScale(level, TemporalChannel.BLOCK_ENTITY) == 1,
                            "Dimension block hold leaked");
                    AcademyCraft.LOGGER.info("TEMPORAL_CONCURRENT_BLOCKS_GAME_TEST_PASSED");
                })
                .thenSucceed();
    }

    private static final class Instance extends GameTestData.Instance {
        private Instance(GameTestData info) { super(info); }
        @Override public void run(GameTestHelper helper) { verify(helper); }
    }
}
