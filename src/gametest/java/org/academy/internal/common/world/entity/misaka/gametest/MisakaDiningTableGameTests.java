package org.academy.internal.common.world.entity.misaka.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInstance;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import org.academy.AcademyCraft;
import org.academy.internal.common.world.entity.EntityTypes;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.common.world.entity.misaka.MisakaSisterRosterSync;
import org.academy.internal.common.world.inventory.MisakaDiningTableMenu;
import org.academy.internal.common.world.item.Items;
import org.academy.internal.common.world.level.block.Blocks;
import org.academy.internal.common.world.level.block.entity.MisakaDiningTableBlockEntity;
import org.jspecify.annotations.NonNull;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class MisakaDiningTableGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("misaka_dining_table_function");

    private MisakaDiningTableGameTests() {
    }

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent
    private static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(TYPE, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("misaka_dining_table"), new Instance(new TestData<>(
                environment, Identifier.withDefaultNamespace("empty"), 140, 0, true,
                Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static MisakaDiningTableBlockEntity place(GameTestHelper helper, BlockPos relative) {
        helper.setBlock(relative, Blocks.MISAKA_DINING_TABLE.get());
        return (MisakaDiningTableBlockEntity) helper.getLevel().getBlockEntity(helper.absolutePos(relative));
    }

    private static ItemStack meal(int count) {
        return new ItemStack(Items.MISAKA_TOWER.get(), count);
    }

    private static void logistics(GameTestHelper helper) {
        var level = helper.getLevel();
        var relative = new BlockPos(2, 2, 2);
        var table = place(helper, relative);
        var pos = table.getBlockPos();
        var promax = new ItemStack(Items.MISAKA_TOWER_PROMAX.get());
        var bread = new ItemStack(net.minecraft.world.item.Items.BREAD);
        var food = ItemResource.of(meal(1));
        for (var side : Direction.values()) {
            helper.assertFalse(HopperBlockEntity.addItem(null, table, promax.copy(), side).isEmpty(), "Promax " + side);
            helper.assertFalse(HopperBlockEntity.addItem(null, table, bread.copy(), side).isEmpty(), "Bread " + side);
            helper.assertTrue(HopperBlockEntity.addItem(null, table, meal(1), side).isEmpty(), "Hopper " + side);
            var pipe = level.getCapability(Capabilities.Item.BLOCK, pos, side);
            if (pipe == null || pipe.size() != 9) {
                throw helper.assertionException(Component.literal("Pipe missing on " + side));
            }
            try (var tx = Transaction.openRoot()) {
                helper.assertTrue(pipe.insert(ItemResource.of(promax), 1, tx) == 0
                        && pipe.insert(ItemResource.of(bread), 1, tx) == 0, "Pipe filter " + side);
                helper.assertTrue(pipe.extract(food, 1, tx) == 1, "Pipe extraction " + side);
            }
        }
        helper.assertTrue(table.getItem(0).getCount() == 6 && table.hasFood(), "Rolled back pipe extractions");
        helper.setBlock(relative.above(), net.minecraft.world.level.block.Blocks.HOPPER.defaultBlockState()
                .setValue(HopperBlock.FACING, Direction.DOWN));
        var feeder = (HopperBlockEntity) Objects.requireNonNull(level.getBlockEntity(pos.above()));
        feeder.setItem(0, promax.copy());
        feeder.setItem(1, meal(2));
        HopperBlockEntity.pushItemsTick(level, pos.above(), feeder.getBlockState(), feeder);
        helper.assertTrue(feeder.getItem(0).is(Items.MISAKA_TOWER_PROMAX.get())
                && feeder.getItem(1).getCount() == 1 && table.getItem(0).getCount() == 7,
                "Hopper above must skip rejected food and insert one serving");
        feeder.clearContent();
        helper.setBlock(relative.above(), net.minecraft.world.level.block.Blocks.AIR);
        var pipe = level.getCapability(Capabilities.Item.BLOCK, pos, null);
        if (pipe == null) throw helper.assertionException(Component.literal("Unsided capability missing"));
        try (var tx = Transaction.openRoot()) {
            helper.assertTrue(pipe.insert(food, 1, tx) == 1, "Committed pipe insertion");
            tx.commit();
        }
        helper.setBlock(relative.below(), net.minecraft.world.level.block.Blocks.HOPPER);
        var hopper = Objects.requireNonNull((HopperBlockEntity) level.getBlockEntity(pos.below()));
        helper.assertTrue(HopperBlockEntity.suckInItems(level, hopper) && hopper.getItem(0).getCount() == 1
                && table.getItem(0).getCount() == 7, "Hopper below pulls exactly one serving");
        hopper.clearContent();
        helper.setBlock(relative.below(), net.minecraft.world.level.block.Blocks.AIR);

        var player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "dining-test"));
        player.setPos(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5);
        var menu = (MisakaDiningTableMenu) table.createMenu(1, player.getInventory(), player);
        if (menu == null || !menu.stillValid(player) || menu.slots.size() != 45
                || menu.getSlot(0).mayPlace(promax) || menu.getSlot(0).mayPlace(bread)) {
            throw helper.assertionException(Component.literal("Menu layout and filter"));
        }
        player.getInventory().setItem(9, meal(3));
        menu.quickMoveStack(player, 9);
        helper.assertTrue(table.getItem(0).getCount() == 10 && player.getInventory().getItem(9).isEmpty(),
                "Shift-click shares the hopper inventory");
        var saved = table.saveWithoutMetadata(level.registryAccess());
        menu.quickMoveStack(player, 0);
        helper.assertTrue(!table.hasFood() && player.getInventory().countItem(Items.MISAKA_TOWER.get()) == 10,
                "Shift-click returns all servings");
        player.getInventory().clearContent();
        table.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), saved));
        var visible = table.getUpdateTag(level.registryAccess());
        helper.assertTrue(table.getItem(0).getCount() == 10 && visible.getBooleanOr("food_visible", false)
                && !visible.contains("Items"), "Save persists inventory; render sync only sends presence");
        level.destroyBlock(pos, true);
        var drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(1));
        helper.assertTrue(drops.stream().map(ItemEntity::getItem).filter(stack -> stack.is(Items.MISAKA_TOWER.get()))
                .mapToInt(ItemStack::getCount).sum() == 10 && !menu.stillValid(player),
                "Breaking the table must drop its contents once and invalidate its menu");
        helper.assertTrue(drops.stream().map(ItemEntity::getItem).filter(stack -> stack.is(Items.MISAKA_DINING_TABLE.get()))
                .mapToInt(ItemStack::getCount).sum() == 1, "Table loot is one table");
        drops.forEach(ItemEntity::discard);
    }

    private static MisakaSisterEntity sister(GameTestHelper helper, int x, int z, int hunger, boolean awake) {
        var sister = helper.spawn(EntityTypes.MISAKA_SISTER.get(), x, 2, z);
        sister.setNoAi(true);
        sister.setNoGravity(true);
        MisakaSisterRosterSync.ensureRegistered(sister);
        var record = sister.rosterRecord().orElseThrow();
        record.awakened = awake;
        record.perception = awake ? 10 : 0;
        sister.bindToRecord(record);
        sister.getFoodData().setFoodLevel(hunger);
        sister.syncFoodLevel();
        MisakaSisterRosterSync.syncStarvingToRoster(sister);
        return sister;
    }

    private static void serve(GameTestHelper helper) {
        var hungry = sister(helper, 1, 1, 0, true);
        var nearlyFull = sister(helper, 2, 1, 13, true);
        var full = sister(helper, 3, 3, 20, true);
        var asleep = sister(helper, 2, 3, 5, false);
        var downed = sister(helper, 3, 2, 4, true);
        downed.hurtServer(helper.getLevel(), downed.damageSources().generic(), 100);
        helper.assertTrue(downed.isIncapacitated() && hungry.isStarving(), "Initial sister states");
        var record = hungry.rosterRecord().orElseThrow();
        var favor = Map.copyOf(record.favorByPlayerName);
        var first = place(helper, new BlockPos(1, 2, 3));
        var second = place(helper, new BlockPos(3, 2, 1));
        first.setItem(0, meal(3));
        second.setItem(0, meal(3));
        int nutrition = Objects.requireNonNull(meal(1).get(DataComponents.FOOD), "Fixture meal lacks food data").nutrition();
        var sequence = helper.startSequence().thenWaitUntil(() -> helper.assertTrue(hungry.getFoodLevel() > 0, "First meal"))
                .thenExecute(() -> {
                    helper.assertTrue(hungry.getFoodLevel() == nutrition && !record.starving && !hungry.isStarving(),
                            "Overlapping tables feed once and clear starvation immediately");
                    helper.assertTrue(first.getItem(0).getCount() + second.getItem(0).getCount() == 5,
                            "Only one serving consumed");
                })
                .thenExecuteAfter(42, () -> {
                    helper.assertTrue(hungry.getFoodLevel() == 2 * nutrition && record.perception == 14
                            && record.favorByPlayerName.equals(favor), "Two autonomous meals without favor gain");
                    helper.assertTrue(first.getItem(0).getCount() + second.getItem(0).getCount() == 4,
                            "No third serving when it would overfill");
                    helper.assertTrue(nearlyFull.getFoodLevel() == 13 && full.getFoodLevel() == 20
                            && !asleep.isAwakened() && downed.isIncapacitated() && downed.getFoodLevel() == 4,
                            "Do not waste food, awaken or recover sisters");
                    first.clearContent();
                    second.clearContent();
                });
        checkChunkBoundary(helper, sequence, full, nutrition);
    }

    private static void checkChunkBoundary(GameTestHelper helper, GameTestSequence sequence,
                                           MisakaSisterEntity sister, int nutrition) {
        var home = sister.position();
        var chunk = sister.chunkPosition();
        var state = Blocks.MISAKA_DINING_TABLE.get().defaultBlockState();
        var corner = new BlockPos(chunk.getMinBlockX() - 16, sister.getBlockY(), chunk.getMinBlockZ() - 16);
        // Tick both tables against the real server entity index without loading or modifying distant chunks.
        var outside = new MisakaDiningTableBlockEntity(corner.west(), state);
        var diagonal = new MisakaDiningTableBlockEntity(corner, state);
        outside.setItem(0, meal(1));
        diagonal.setItem(0, meal(1));
        var level = helper.getLevel();
        sequence.thenExecute(() -> {
                    sister.setPos(chunk.getMinBlockX() + 0.05, home.y + 10, chunk.getMaxBlockZ() + 0.5);
                    sister.getFoodData().setFoodLevel(20 - nutrition);
                    sister.syncFoodLevel();
                })
                .thenExecuteFor(21, () -> MisakaDiningTableBlockEntity.tick(level, outside.getBlockPos(), state, outside))
                .thenExecute(() -> helper.assertTrue(outside.hasFood() && sister.getFoodLevel() == 20 - nutrition,
                        "Hitbox crossing the boundary must not bring a second-neighbor chunk into range"))
                .thenExecuteFor(21, () -> MisakaDiningTableBlockEntity.tick(level, corner, state, diagonal))
                .thenExecute(() -> {
                    sister.setPos(home);
                    helper.assertTrue(!diagonal.hasFood() && sister.getFoodLevel() == 20,
                            "The far corner of a diagonally adjacent chunk must be in range");
                }).thenSucceed();
    }

    private static final class Instance extends GameTestInstance {
        static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);

        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info) {
            super(info);
        }

        @Override
        public void run(@NonNull GameTestHelper helper) {
            logistics(helper);
            serve(helper);
        }

        @Override public @NonNull MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected @NonNull MutableComponent typeDescription() { return Component.literal("Misaka dining table"); }
    }
}
