package org.academy.internal.common.ability.spatial;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.ability.spatial.BlockSpatialTransfers;

import java.util.List;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class ZeroDimensionBlockGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("zero_dimension_blocks_function");

    @SubscribeEvent public static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent public static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(TYPE, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("zero_dimension_blocks"), new Instance(new TestData<>(
                environment, Identifier.withDefaultNamespace("empty"), 180, 0, true,
                Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static void exercise(GameTestHelper helper) {
        var source = helper.getLevel();
        var destination = source.getServer().getLevel(Level.NETHER);
        helper.assertTrue(destination != null, "Missing remote dimension");
        var actor = helper.spawn(EntityTypes.COW, 2, 3, 2);
        actor.setNoAi(true);
        actor.setNoGravity(true);
        var from = helper.absolutePos(new BlockPos(5, 3, 5));
        var to = new BlockPos(from.getX() + 128, destination.getMaxY() - 8, from.getZ());
        for (var position : BlockPos.betweenClosed(to.offset(-1, -1, -1), to.offset(4, 2, 4))) {
            destination.getChunkAt(position);
            destination.setBlockAndUpdate(position, position.getY() == to.getY() - 1
                    ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
        }
        source.setBlockAndUpdate(from, Blocks.CHEST.defaultBlockState());
        source.setBlockAndUpdate(from.east(), Blocks.FURNACE.defaultBlockState());
        source.setBlockAndUpdate(from.east(2), Blocks.STONE.defaultBlockState());
        var chest = (ChestBlockEntity) source.getBlockEntity(from);
        chest.setItem(0, new ItemStack(Items.DIAMOND, 7));
        var furnace = (FurnaceBlockEntity) source.getBlockEntity(from.east());
        furnace.setItem(0, new ItemStack(Items.IRON_ORE, 3));
        var request = new BlockSpatialTransfers.Request(source.dimension(), List.of(from, from.east(), from.east(2)),
                destination.dimension(), to, Rotation.CLOCKWISE_90);
        var denied = BlockSpatialTransfers.prepare(actor, request, (level, position) -> false);
        helper.assertTrue(denied.status() == BlockSpatialTransfers.Status.DENIED && chest.getItem(0).getCount() == 7,
                "Denied block migration changed the container");
        var stale = BlockSpatialTransfers.prepare(actor, request, (level, position) -> true);
        helper.assertTrue(stale.status() == BlockSpatialTransfers.Status.READY, "Cannot prepare block transfer " + stale);
        source.setBlockAndUpdate(from.east(2), Blocks.DIRT.defaultBlockState());
        helper.assertTrue(BlockSpatialTransfers.commit(actor, stale.preview().id(), (level, position) -> true).status()
                        == BlockSpatialTransfers.Status.STALE && source.getBlockState(from).is(Blocks.CHEST),
                "Changed source was consumed");
        source.setBlockAndUpdate(from.east(2), Blocks.STONE.defaultBlockState());
        var ready = BlockSpatialTransfers.prepare(actor, request, (level, position) -> true);
        helper.assertTrue(ready.status() == BlockSpatialTransfers.Status.READY && ready.preview().count() == 3,
                "Block plan did not expose all cells " + ready);
        furnace.setItem(0, new ItemStack(Items.IRON_ORE, 6));
        var moved = BlockSpatialTransfers.commit(actor, ready.preview().id(), (level, position) -> true);
        helper.assertTrue(moved.transferred(), "Cross-dimension block transfer failed " + moved);
        helper.assertTrue(source.getBlockState(from).isAir() && source.getBlockState(from.east()).isAir()
                        && source.getBlockState(from.east(2)).isAir(), "Source cells were not vacated");
        helper.assertTrue(((ChestBlockEntity) destination.getBlockEntity(to)).getItem(0).getCount() == 7,
                "Chest inventory was lost or duplicated");
        helper.assertTrue(((FurnaceBlockEntity) destination.getBlockEntity(to.south())).getItem(0).getCount() == 6,
                "Live furnace inventory was replaced by its stale preview image");
        helper.assertTrue(destination.getBlockState(to.south(2)).is(Blocks.STONE), "Rotation did not preserve relative positions");
        helper.assertTrue(BlockSpatialTransfers.commit(actor, ready.preview().id(), (level, position) -> true).status()
                        == BlockSpatialTransfers.Status.STALE, "A committed plan was replayed");

        var left = from.south(3);
        var state = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.TYPE, ChestType.LEFT);
        var right = left.relative(ChestBlock.getConnectedDirection(state));
        source.setBlock(left, state, 2);
        source.setBlock(right, state.setValue(ChestBlock.TYPE, ChestType.RIGHT), 2);
        ((ChestBlockEntity) source.getBlockEntity(left)).setItem(0, new ItemStack(Items.GOLD_INGOT, 5));
        ((ChestBlockEntity) source.getBlockEntity(right)).setItem(0, new ItemStack(Items.IRON_INGOT, 9));
        var pair = BlockSpatialTransfers.prepare(actor, new BlockSpatialTransfers.Request(source.dimension(), List.of(left),
                destination.dimension(), to.east(3), Rotation.NONE), (level, position) -> true);
        helper.assertTrue(pair.status() == BlockSpatialTransfers.Status.READY && pair.preview().count() == 2,
                "Associated double chest was not expanded before charging " + pair);
        helper.assertTrue(BlockSpatialTransfers.commit(actor, pair.preview().id(), (level, position) -> true).transferred(),
                "Double chest transfer failed");
        for (var position : ready.preview().destinations()) destination.setBlockAndUpdate(position, Blocks.AIR.defaultBlockState());
        for (var position : pair.preview().destinations()) destination.setBlockAndUpdate(position, Blocks.AIR.defaultBlockState());
        source.setBlockAndUpdate(from, Blocks.STONE.defaultBlockState());
        var withVacancy = new BlockSpatialTransfers.Request(source.dimension(), List.of(from, from.east()),
                destination.dimension(), to, Rotation.NONE);
        var vacancy = BlockSpatialTransfers.prepare(actor, withVacancy, (level, position) -> true);
        source.setBlockAndUpdate(from.east(), Blocks.DIRT.defaultBlockState());
        helper.assertTrue(BlockSpatialTransfers.commit(actor, vacancy.preview().id(), (level, position) -> true).status()
                == BlockSpatialTransfers.Status.STALE, "A newly filled source vacancy was silently ignored");
        source.setBlockAndUpdate(from.east(), Blocks.AIR.defaultBlockState());
        var initial = BlockSpatialTransfers.prepare(actor, withVacancy, (level, position) -> true);
        var relocated = BlockSpatialTransfers.relocate(actor, initial.preview().id(), to.east(), (level, position) -> true);
        helper.assertTrue(relocated.status() == BlockSpatialTransfers.Status.READY
                && relocated.preview().destinations().equals(List.of(to.east())), "Relocation did not move the preview");
        helper.assertTrue(BlockSpatialTransfers.commit(actor, initial.preview().id(), (level, position) -> true).status()
                == BlockSpatialTransfers.Status.STALE, "Relocation left a replayable old plan");
        source.setBlockAndUpdate(from, Blocks.DIRT.defaultBlockState());
        helper.assertTrue(BlockSpatialTransfers.relocate(actor, relocated.preview().id(), to.east(2), (level, position) -> true).status()
                == BlockSpatialTransfers.Status.STALE, "Relocation selected a changed source");
        BlockSpatialTransfers.cancel(actor, relocated.preview().id());
        source.setBlockAndUpdate(from, Blocks.CHEST.defaultBlockState());
        ((ChestBlockEntity) source.getBlockEntity(from)).setItem(0, new ItemStack(Items.EMERALD, 11));
        injectRecovery(actor, from, destination, to, false);
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(
                        !org.academy.internal.common.structure.transaction.PayloadIsolation.locked(source, from), "Rollback recovery still holds source lock"))
                .thenExecute(() -> {
                    helper.assertTrue(destination.getBlockState(to).isAir()
                            && ((ChestBlockEntity) source.getBlockEntity(from)).getItem(0).getCount() == 11,
                            "Undecided recovery did not restore sole source ownership");
                    injectRecovery(actor, from, destination, to, true);
                }).thenWaitUntil(() -> helper.assertTrue(
                        !org.academy.internal.common.structure.transaction.PayloadIsolation.locked(source, from), "Commit recovery still holds source lock"))
                .thenExecute(() -> {
                    helper.assertTrue(source.getBlockState(from).isAir()
                            && ((ChestBlockEntity) destination.getBlockEntity(to)).getItem(0).getCount() == 11,
                            "Decided recovery did not retain sole destination ownership");
                    destination.setBlockAndUpdate(to, Blocks.AIR.defaultBlockState());
                    actor.discard();
                }).thenSucceed();
    }

    /** Writes a crash image through the real journal without adding a production fault-injection switch. */
    private static void injectRecovery(net.minecraft.world.entity.LivingEntity actor, BlockPos from,
                                       net.minecraft.server.level.ServerLevel destination, BlockPos to, boolean decided) {
        try {
            var source = (net.minecraft.server.level.ServerLevel) actor.level();
            var ready = BlockSpatialTransfers.prepare(actor, new BlockSpatialTransfers.Request(source.dimension(), List.of(from),
                    destination.dimension(), to, Rotation.NONE), (level, position) -> true);
            if (ready.status() != BlockSpatialTransfers.Status.READY) throw new IllegalStateException("Cannot create recovery plan " + ready);
            var plansField = BlockTransferRuntime.class.getDeclaredField("PLANS");
            plansField.setAccessible(true);
            var plan = (BlockTransferRuntime.Plan) ((java.util.Map<?, ?>) plansField.get(null)).get(ready.preview().id());
            var encode = BlockTransferTransactions.class.getDeclaredMethod("encode", BlockTransferRuntime.Plan.class);
            encode.setAccessible(true);
            var record = (org.academy.internal.common.structure.transaction.StructureTransactionJournal.Record) encode.invoke(null, plan);
            record = record.withTarget(record.transactionId()).withStage(
                    org.academy.internal.common.structure.transaction.StructureTransactionJournal.Stage.COPIED);
            if (decided) record = record.withStage(org.academy.internal.common.structure.transaction.StructureTransactionJournal.Stage.COMMIT_DECIDED);
            var contextMethod = BlockTransferTransactions.class.getDeclaredMethod("context", net.minecraft.server.MinecraftServer.class);
            contextMethod.setAccessible(true);
            var context = contextMethod.invoke(null, source.getServer());
            var journalField = context.getClass().getDeclaredField("journal");
            journalField.setAccessible(true);
            var journal = (org.academy.internal.common.structure.transaction.StructureTransactionJournal) journalField.get(context);
            journal.persist(record);
            var payload = plan.cells().getFirst().after();
            org.academy.internal.common.structure.transaction.StructureCellPayload.write(destination, to, payload, 2);
            org.academy.internal.common.structure.transaction.PayloadIsolation.lock(source, List.of(from), record.transactionId());
            org.academy.internal.common.structure.transaction.PayloadIsolation.lock(destination, List.of(to), record.transactionId());
            BlockSpatialTransfers.cancel(actor, ready.preview().id());
        } catch (ReflectiveOperationException | java.io.IOException failure) { throw new IllegalStateException(failure); }
    }

    private static final class Instance extends GameTestInstance {
        static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);
        Instance(TestData<Holder<TestEnvironmentDefinition<?>>> data) { super(data); }
        @Override public void run(GameTestHelper helper) { exercise(helper); }
        @Override public MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected MutableComponent typeDescription() { return Component.literal("zero dimension blocks"); }
    }
}
