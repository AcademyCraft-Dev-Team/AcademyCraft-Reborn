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
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.ability.AbilityResourceAccount;
import org.academy.api.server.ability.spatial.EntitySpatialTransfers;
import org.academy.api.server.ability.spatial.SpatialTransferOperations;
import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.List;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class ZeroDimensionOperationsGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("zero_dimension_operations_function");

    @SubscribeEvent public static void type(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }
    @SubscribeEvent public static void tests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(TYPE, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("zero_dimension_operations"), new Instance(new TestData<>(
                environment, Identifier.withDefaultNamespace("empty"), 500, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static void exercise(GameTestHelper helper) {
        var level = helper.getLevel();
        var remote = level.getServer().getLevel(Level.NETHER);
        if (remote == null) throw helper.assertionException(Component.literal("Missing Nether dimension"));
        var caster = helper.spawn(EntityTypes.COW, 2, 3, 2);
        var target = helper.spawn(EntityTypes.COW, 5, 3, 5);
        caster.setNoAi(true); caster.setNoGravity(true);
        target.setNoAi(true); target.setNoGravity(true);
        var origin = target.position();
        var end = new Vec3(origin.x + 256, remote.getMaxY() - 8, origin.z);
        for (var cell : BlockPos.betweenClosed(BlockPos.containing(end).offset(-5, -2, -5), BlockPos.containing(end).offset(5, 3, 5))) {
            remote.getChunkAt(cell);
            remote.setBlockAndUpdate(cell, Blocks.AIR.defaultBlockState());
        }
        var paid = new ArrayList<Float>();
        var refunded = new ArrayList<Float>();
        var authority = new SpatialTransferOperations.Authority(() -> true, (amount, ticks) -> {
            paid.add(amount);
            return new AbilityResourceAccount.Debit() {
                boolean settled;
                public double amount() { return amount; }
                public void commit() { settled = true; }
                public void rollback() { if (!settled) { refunded.add(amount); settled = true; } }
            };
        }, entity -> true, entity -> entity == caster, (world, position) -> true, 4, handle -> {});
        var handle = new SpatialTransferOperations.Handle[1];
        var nearby = new LivingEntity[2];
        var request = new SpatialTransferOperations.Request(SpatialTransferOperations.Kind.ENTITY,
                new EntitySpatialTransfers.Address(level.dimension(), origin), new EntitySpatialTransfers.Address(remote.dimension(), end),
                target.getUUID(), List.of(), Rotation.NONE, false, true, false);
        handle[0] = SpatialTransferOperations.prepare(caster, request, authority);
        helper.assertTrue(handle[0] != null && paid.equals(List.of(20f)), "Preparation did not reserve its initial payment");
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(handle[0].status() == SpatialTransferOperations.Status.READY,
                        "Send did not become ready " + handle[0].detail()))
                .thenExecute(() -> {
                    helper.assertTrue(handle[0].commit(), "Paid send failed " + handle[0].detail());
                    helper.assertTrue(paid.equals(List.of(20f, 140f)) && refunded.isEmpty(), "Wrong cross-dimension debit " + paid);
                    helper.assertTrue(!handle[0].commit() && SpatialTransferOperations.current(caster) == null, "Committed handle replayed");
                    var arrived = remote.getEntity(target.getUUID());
                    helper.assertTrue(arrived != null && arrived.position().distanceToSqr(end) < .001, "Destination did not own target");
                    var local = caster.position().add(0, 0, 4);
                    handle[0] = SpatialTransferOperations.prepare(caster, new SpatialTransferOperations.Request(
                            SpatialTransferOperations.Kind.ENTITY, request.destination(), new EntitySpatialTransfers.Address(level.dimension(), local),
                            target.getUUID(), List.of(), Rotation.NONE, true, false, true), authority);
                    caster.setPos(caster.position().add(1, 0, 0));
                }).thenWaitUntil(() -> helper.assertTrue(handle[0].status() == SpatialTransferOperations.Status.READY,
                        "Fetch did not become ready " + handle[0].detail()))
                .thenExecute(() -> {
                    helper.assertTrue(handle[0].commit(), "Fetch failed " + handle[0].detail());
                    var fetched = level.getEntity(target.getUUID());
                    if (fetched == null || !(fetched.position().distanceToSqr(caster.position().add(0, 0, 4)) < .001)) {
                        throw helper.assertionException(Component.literal("Fetch did not follow caster position"));
                    }
                    helper.assertTrue(paid.equals(List.of(20f, 140f, 20f, 180f)), "Wrong fetch surcharge " + paid);
                    fetched.discard();
                    nearby[0] = helper.spawn(EntityTypes.COW, 5, 3, 5);
                    nearby[1] = helper.spawn(EntityTypes.COW, 6, 3, 5);
                    nearby[1].setPos(nearby[0].position().add(1.5, 0, 0));
                    for (var living : nearby) { ((Mob) living).setNoAi(true); living.setNoGravity(true); }
                    handle[0] = SpatialTransferOperations.prepare(caster, new SpatialTransferOperations.Request(
                            SpatialTransferOperations.Kind.ENTITY, new EntitySpatialTransfers.Address(level.dimension(), nearby[0].position()),
                            new EntitySpatialTransfers.Address(level.dimension(), caster.position().add(0, 0, 4)), null,
                            List.of(), Rotation.NONE, false, false, false), authority);
                }).thenWaitUntil(() -> helper.assertTrue(handle[0].status() == SpatialTransferOperations.Status.SELECTING,
                        "Multiple targets did not enter candidate selection " + handle[0].detail()))
                .thenExecute(() -> helper.assertTrue(handle[0].select(nearby[1].getUUID()), "Candidate at 1.5 blocks could not be selected"))
                .thenWaitUntil(() -> helper.assertTrue(handle[0].status() == SpatialTransferOperations.Status.READY,
                        "Selected candidate did not become ready " + handle[0].detail()))
                .thenExecute(() -> {
                    helper.assertTrue(handle[0].commit() && nearby[1].position().distanceToSqr(caster.position().add(0, 0, 4)) < .001,
                            "Selected candidate did not transfer");
                    for (var living : nearby) living.discard();
                    remote.setBlockAndUpdate(BlockPos.containing(end), Blocks.STONE.defaultBlockState());
                    handle[0] = SpatialTransferOperations.prepare(caster, new SpatialTransferOperations.Request(
                            SpatialTransferOperations.Kind.BLOCKS, request.destination(),
                            new EntitySpatialTransfers.Address(level.dimension(), caster.position().add(0, 0, 4)),
                            null, List.of(BlockPos.containing(end)), Rotation.NONE, true, false, true), authority);
                    caster.setPos(caster.position().add(1, 0, 0));
                }).thenWaitUntil(() -> helper.assertTrue(handle[0].status() == SpatialTransferOperations.Status.READY,
                        "Block fetch did not become ready " + handle[0].detail()))
                .thenExecute(() -> {
                    var arrival = BlockPos.containing(caster.position().add(0, 0, 4));
                    var preview = handle[0].preview();
                    helper.assertTrue(preview != null && preview.destinationBlocks().equals(List.of(arrival)), "Moving block preview became stale");
                    helper.assertTrue(handle[0].commit() && level.getBlockState(arrival).is(Blocks.STONE)
                            && remote.getBlockState(BlockPos.containing(end)).isAir(), "Block fetch did not commit its relocated preview");
                    helper.assertTrue(paid.equals(List.of(20f, 140f, 20f, 180f, 20f, 80f, 20f, 168f)), "Wrong candidate/block fetch payment " + paid);
                    level.setBlockAndUpdate(arrival, Blocks.AIR.defaultBlockState());
                    handle[0] = SpatialTransferOperations.prepare(caster, new SpatialTransferOperations.Request(
                            SpatialTransferOperations.Kind.ENTITY, new EntitySpatialTransfers.Address(level.dimension(), caster.position()),
                            new EntitySpatialTransfers.Address(level.dimension(), caster.position().add(4, 0, 0)), caster.getUUID(),
                            List.of(), Rotation.NONE, false, false, false), authority);
                    if (handle[0] == null) throw helper.assertionException(Component.literal("Cancellation fixture was rejected"));
                    handle[0].cancel();
                    helper.assertTrue(handle[0].status() == SpatialTransferOperations.Status.CANCELLED && refunded.isEmpty(),
                            "User cancellation refunded the preparation fee");
                    caster.discard();
                }).thenSucceed();
    }

    private static final class Instance extends GameTestInstance {
        static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);
        Instance(TestData<Holder<TestEnvironmentDefinition<?>>> data) { super(data); }
        @Override public void run(@NonNull GameTestHelper helper) { exercise(helper); }
        @Override public @NonNull MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected @NonNull MutableComponent typeDescription() { return Component.literal("zero dimension operations"); }
    }
}
