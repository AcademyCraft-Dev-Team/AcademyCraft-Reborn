package org.academy.internal.server.time.gametest;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInstance;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.gametest.GameTestData;
import org.academy.api.server.time.*;

import java.util.List;

@EventBusSubscriber
public final class TemporalBlockReplayGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("temporal_block_replay_function");
    private static final BlockPos CENTER = new BlockPos(3, 3, 3);
    private static final BlockPos TRACKED = CENTER.west();
    private static final BlockPos LOST = CENTER.east();
    private static final BlockPos IMMUNE = CENTER.north();
    private static final BlockPos EXPORTED = CENTER.north().east();
    private static final BlockPos DISPLAY = CENTER.south().west();
    private static final BlockPos CONTAINER = CENTER.south().east();
    private static final BlockPos EXTERNAL = CENTER.south();
    private static final BlockPos OUTSIDE = CENTER.offset(2, 0, 2);

    private TemporalBlockReplayGameTests() {
    }

    @SubscribeEvent
    public static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent
    public static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(AcademyCraft.academy("time/block_replay"),
                new TestEnvironmentDefinition.AllOf(List.of()));
        var data = GameTestData.of(environment, Identifier.withDefaultNamespace("empty"),
                40, 0, true, Rotation.NONE, false, 1, 1, false, 16);
        event.registerTest(AcademyCraft.academy("time_block_replay"), new Instance(data));
    }

    private static ItemEntity breakForDrop(GameTestHelper helper, BlockPos pos, Block expected) {
        var level = helper.getLevel();
        var absolute = helper.absolutePos(pos);
        helper.assertTrue(level.destroyBlock(absolute, true), "Block was not destroyed");
        var drops = level.getEntities(EntityTypes.ITEM, new AABB(absolute).inflate(0.4),
                item -> item.isAlive() && item.getItem().is(expected.asItem()));
        helper.assertValueEqual(drops.size(), 1, "Expected exactly one original drop for " + expected);
        var item = drops.getFirst();
        item.setNoGravity(true);
        item.setDeltaMovement(Vec3.ZERO);
        return item;
    }

    private static void verify(GameTestHelper helper) {
        var level = helper.getLevel();
        var service = TemporalApi.get(level.getServer());
        var center = helper.absolutePos(CENTER);
        var scope = TemporalScope.sphere(level.dimension(), Vec3.atCenterOf(center), 2.5);
        helper.setBlock(CENTER, Blocks.STONE);
        helper.setBlock(TRACKED, Blocks.DIRT);
        helper.setBlock(LOST, Blocks.OAK_PLANKS);
        helper.setBlock(IMMUNE, Blocks.BIRCH_PLANKS);
        helper.setBlock(EXPORTED, Blocks.IRON_BLOCK);
        helper.setBlock(DISPLAY.below(), Blocks.STONE);
        helper.setBlock(DISPLAY, Blocks.OAK_SIGN);
        var sign = helper.getBlockEntity(DISPLAY, SignBlockEntity.class);
        var front = SignTextSlot.FRONT;
        sign.setText(sign.getText(front).asMutable().setLine(0, Component.literal("recorded")).asImmutable(), front);
        helper.setBlock(CONTAINER, Blocks.AIR);
        helper.setBlock(EXTERNAL, Blocks.STONE);
        helper.setBlock(OUTSIDE, Blocks.STONE);
        var timeline = service.record(scope, 4, TemporalTimeline.Profile.WORLD);
        var immunity = new TemporalImmunityLease[1];
        var drops = new ItemEntity[2];
        Runnable cleanup = () -> {
            timeline.close();
            if (immunity[0] != null) immunity[0].close();
            for (var drop : drops) if (drop != null && drop.isAlive()) drop.discard();
        };
        helper.runAtTickTime(39, cleanup);
        helper.startSequence()
                .thenExecuteAfter(1, () -> {
                    helper.setBlock(CENTER, Blocks.ANDESITE);
                    helper.setBlock(CENTER, Blocks.COBBLESTONE);
                    helper.setBlock(OUTSIDE, Blocks.ANDESITE);
                    helper.setBlock(EXTERNAL, Blocks.GOLD_BLOCK);
                    helper.setBlock(DISPLAY, Blocks.AIR);
                    helper.setBlock(CONTAINER, Blocks.CHEST);
                    helper.getBlockEntity(CONTAINER, ChestBlockEntity.class).setItem(0, new ItemStack(Items.DIAMOND, 3));
                    drops[0] = breakForDrop(helper, TRACKED, Blocks.DIRT);
                    breakForDrop(helper, LOST, Blocks.OAK_PLANKS).discard();
                    drops[1] = breakForDrop(helper, IMMUNE, Blocks.BIRCH_PLANKS);
                    immunity[0] = service.acquireTimeControlImmunity(drops[1]);
                    FallingBlockEntity.fall(level, helper.absolutePos(EXPORTED), Blocks.IRON_BLOCK.defaultBlockState()).discard();
                })
                .thenExecuteAfter(1, () -> {

                    helper.setBlock(CENTER, Blocks.DIAMOND_BLOCK);
                    helper.assertTrue(timeline.rewind(4, 4) > 0, "Missing block history");
                    helper.assertTrue(service.effectiveScale(level, center, TemporalChannel.RANDOM_TICK) == 0
                                    && service.effectiveScale(level, center, TemporalChannel.BLOCK_ENTITY) == 0
                                    && service.effectiveScale(level, helper.absolutePos(OUTSIDE), TemporalChannel.RANDOM_TICK) == 1,
                            "Regional hold crossed its boundary");

                    helper.setBlock(EXTERNAL, Blocks.IRON_BLOCK);
                    helper.setBlock(EXTERNAL, Blocks.GOLD_BLOCK);
                })
                .thenExecuteAfter(2, () -> {
                    helper.assertBlockPresent(Blocks.STONE, CENTER);
                    helper.assertBlockPresent(Blocks.ANDESITE, OUTSIDE);
                    helper.assertBlockPresent(Blocks.GOLD_BLOCK, EXTERNAL);
                    helper.assertBlockPresent(Blocks.DIRT, TRACKED);
                    helper.assertBlockPresent(Blocks.AIR, LOST);
                    helper.assertBlockPresent(Blocks.AIR, IMMUNE);
                    helper.assertBlockPresent(Blocks.AIR, EXPORTED);
                    helper.assertTrue(!drops[0].isAlive() && drops[1].isAlive(), "Wrong resource reclaimed");
                    var chest = helper.getBlockEntity(CONTAINER, ChestBlockEntity.class);
                    helper.assertTrue(ItemStack.matches(chest.getItem(0), new ItemStack(Items.DIAMOND, 3)),
                            "Container contents changed");
                    var restored = helper.getBlockEntity(DISPLAY, SignBlockEntity.class);
                    var messages = restored.getText(front).getMessages(false);
                    helper.assertTrue(!messages.isEmpty() && messages.getFirst().getString().equals("recorded"),
                            "Sign data was not restored");
                    helper.assertTrue(timeline.skippedChanges() >= 5, "Missing conflict count");
                    timeline.resume();
                    helper.assertTrue(service.effectiveScale(level, center, TemporalChannel.BLOCK_ENTITY) == 1,
                            "Block hold leaked after resume");
                    helper.setBlock(CENTER, Blocks.COBBLESTONE);
                })
                .thenExecuteAfter(5, () -> helper.setBlock(CENTER, Blocks.ANDESITE))
                .thenExecuteAfter(1, () -> timeline.rewind(4, 4))
                .thenExecuteAfter(2, () -> {
                    try {
                        helper.assertBlockPresent(Blocks.COBBLESTONE, CENTER);
                        AcademyCraft.LOGGER.info("TEMPORAL_BLOCK_REPLAY_GAME_TEST_PASSED skipped={}", timeline.skippedChanges());
                    } finally {
                        cleanup.run();
                    }
                })
                .thenSucceed();
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);

        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info) {
            super(info);
        }

        @Override
        public void run(GameTestHelper helper) {
            verify(helper);
        }

        @Override
        public MapCodec<? extends GameTestInstance> codec() {
            return CODEC;
        }

        @Override
        protected MutableComponent typeDescription() {
            return Component.literal("Regional block time replay");
        }
    }
}
