package org.academy.internal.common.ability.program;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramInputView;
import org.academy.api.common.ability.program.ProgramValue;
import org.academy.api.common.ability.program.ProgramVector;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramNodeCatalog;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeCatalog.ExactFilterConfiguration;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static org.academy.api.common.ability.program.ProgramValueTypes.*;

public final class PrecisionBoxQuerySmoke {
    private PrecisionBoxQuerySmoke() {
    }

    public static void verify(ServerPlayer player) {
        var level = player.level();
        var block = player.blockPosition().above(5);
        var air = block.east();
        var center = new ProgramVector(block.getX() + .5, block.getY() + .5, block.getZ() + .5);
        var previous = level.getBlockState(block);
        var previousAir = level.getBlockState(air);
        var inside = new ArmorStand(level, center.x(), center.y(), center.z());
        var outside = new ArmorStand(level, center.x() + 1, center.y(), center.z());
        try {
            check(level.addFreshEntity(inside) && level.addFreshEntity(outside), "Entity fixture could not spawn");
            level.setBlock(block, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(air, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            var other = center.add(new ProgramVector(-.25, -.25, -.25));
            var blocks = ProgramFactorBoxQuery.run(player, "block", false, center, other);
            check(blocks.equals(List.of(new ProgramFactor.Vector(center))), "Box omitted or duplicated its boundary block");
            var airCenter = center.add(new ProgramVector(1, 0, 0));
            check(ProgramFactorBoxQuery.run(player, "block", true, airCenter, center)
                    .equals(List.of(new ProgramFactor.Vector(center), new ProgramFactor.Vector(airCenter))),
                    "Air toggle did not return solid and empty cells together");
            check(ProgramFactorBoxQuery.run(player, "block", false, center, airCenter)
                    .equals(List.of(new ProgramFactor.Vector(center))), "Block query included an empty cell");
            var entities = ProgramFactorBoxQuery.run(player, "entity", true, center, other);
            check(entities.contains(new ProgramFactor.Entity(inside.getUUID()))
                    && !entities.contains(new ProgramFactor.Entity(outside.getUUID())), "Incorrect entity boundary inclusion");
            var distant = new ProgramVector(player.getX() + 24.01, player.getY(), player.getZ());
            try {
                ProgramFactorBoxQuery.run(player, "entity", false, center, distant);
                throw new IllegalStateException("Accelerator accepted a box corner beyond 24 blocks");
            } catch (IllegalArgumentException expected) {
                // Out-of-range queries fail before reading the world.
            }
        } finally {
            inside.discard();
            outside.discard();
            level.setBlock(block, previous, Block.UPDATE_CLIENTS);
            level.setBlock(air, previousAir, Block.UPDATE_CLIENTS);
        }
    }

    @SuppressWarnings("unchecked")
    public static void verifyPages(ServerPlayer player) {
        var level = player.level();
        var low = player.blockPosition().offset(-8, 4, -8);
        var high = low.offset(15, 7, 15);
        var before = new HashMap<BlockPos, BlockState>();
        BlockPos.betweenClosed(low, high).forEach(pos -> before.put(pos.immutable(), level.getBlockState(pos)));
        var executors = AbilityProgramDefinitions.require(AcceleratorProgramNodeCatalog.ACCELERATOR).executors();
        var box = (ProgramNodeExecutor<ProgramFactorSpatialNodes.BoxConfiguration>)
                Objects.requireNonNull(executors.find(CommonProgramNodeIds.FACTOR_BOX_TARGETS));
        var exact = (ProgramNodeExecutor<ExactFilterConfiguration>)
                Objects.requireNonNull(executors.find(
                        Objects.requireNonNull(ProgramFactorCatalog.variant(CommonProgramNodeIds.FILTER_BLOCK_EXACT))));
        var exists = (ProgramNodeExecutor<Boolean>)
                Objects.requireNonNull(executors.find(AcademyCraft.academy("program/core/query/factor_block_exists")));
        var corners = new ProgramInputView(Map.of("from", List.of(new ProgramValue<>(VECTOR, new ProgramVector(high.getX(), high.getY(), high.getZ()))),
                "to", List.of(new ProgramValue<>(VECTOR, new ProgramVector(low.getX(), low.getY(), low.getZ())))));
        try {
            for (var mode : List.of("minecraft:dirt", "minecraft:air", "exists")) {
                boolean air = !mode.equals("minecraft:dirt");
                var initial = (air ? Blocks.AIR : Blocks.DIRT).defaultBlockState();
                before.keySet().forEach(pos -> level.setBlock(pos, initial, Block.UPDATE_CLIENTS));
                var config = new ProgramFactorSpatialNodes.BoxConfiguration("block", air);
                var program = UUID.randomUUID();
                var visited = new HashSet<ProgramFactor>();
                var previous = new ProgramFactor.Collection(List.of());
                for (int cast = 0; cast < 2; cast++) {
                    var invocation = new ProgramInvocationContext(program, 0, null, null, 0, null, null, null);
                    var frame = new ProgramExecutionFrame(ProgramActionTransaction.sequential(),
                            new ServerProgramTargetResolver(player, 24, 1024), invocation, null);
                    var context = new ProgramVmContext(level.getGameTime(), new HashMap<>(), new HashMap<>(), frame);
                    if (!air && cast == 0) verifyNearbyBlocks(player, context, low, before);
                    context.enterNode(1, CommonProgramNodeIds.FACTOR_BOX_TARGETS);
                    var page = box.execute(context, config, corners).outputs().get("value");
                    check(box.execute(context, config, corners).outputs().get("value").equals(page), "Page advanced within a cast");
                    var targets = (ProgramFactor.Collection) page.value();
                    if (!mode.equals("exists")) {
                        targets = (ProgramFactor.Collection) exact.execute(context, new ExactFilterConfiguration(mode),
                                new ProgramInputView(Map.of("blocks", List.of(page)))).outputs().get("blocks").value();
                    }
                    check(targets.values().size() == 1024, mode + " batch " + cast + " did not match 1024 cells");
                    check(targets.intersection(previous).values().isEmpty() && targets.difference(previous).equals(targets),
                            mode + " set operations lost or repeated members");
                    previous = targets;
                    for (var target : targets.values()) {
                        check(visited.add(target), mode + " repeated a cell");
                        var vector = ((ProgramFactor.Vector) target).value();
                        var pos = BlockPos.containing(vector.x(), vector.y(), vector.z());
                        if (mode.equals("exists")) {
                            var input = new ProgramInputView(Map.of("position", List.of(new ProgramValue<>(VECTOR, vector))));
                            check(Boolean.FALSE.equals(exists.execute(context, false, input).outputs().get("exists").value()),
                                    "Block exists reported occupied air");
                        }
                        check(before.containsKey(pos) && level.setBlock(pos, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS),
                                mode + " failed to replace selected block");
                    }
                }
                check(before.keySet().stream().allMatch(pos -> level.getBlockState(pos).is(Blocks.STONE)),
                        mode + " left unfinished cells");
            }
        } finally {
            before.forEach((pos, state) -> level.setBlock(pos, state, Block.UPDATE_CLIENTS));
        }
    }

    @SuppressWarnings("unchecked")
    private static void verifyNearbyBlocks(ServerPlayer player, ProgramVmContext context, BlockPos low, Map<BlockPos, BlockState> fixture) {
        // The same 2048 blocks that require two box pages should fit in one nearby selection.
        var id = AcademyCraft.academy("program/core/query/factor_nearby");
        var nearby = (ProgramNodeExecutor<ProgramFactorSpatialNodes.BoxConfiguration>)
                Objects.requireNonNull(CommonProgramExecutors.INSTANCE.find(id));
        var center = new ProgramVector(low.getX() + 8, low.getY() + 4, low.getZ() + 8);
        var inputs = new ProgramInputView(Map.of("position", List.of(new ProgramValue<>(VECTOR, center)),
                "radius", List.of(new ProgramValue<>(FLOAT, 12.0))));
        context.enterNode(2, id);
        var config = new ProgramFactorSpatialNodes.BoxConfiguration("block", false);
        var selection = (ProgramFactor.Collection) nearby.execute(context, config, inputs).outputs().get("value").value();
        var missing = new HashSet<>(fixture.keySet());
        double previous = -1;
        for (var value : selection.values()) {
            var point = ((ProgramFactor.Vector) value).value();
            double distance = point.subtract(center).lengthSquared();
            check(distance >= previous && distance <= 144, "Nearby blocks are unordered or outside the input radius");
            previous = distance;
            missing.remove(BlockPos.containing(point.x(), point.y(), point.z()));
        }
        check(missing.isEmpty(), "Nearby block query missed " + missing.size() + " cells");
        // Cut through a group of equally distant centers to exercise deterministic eviction.
        var bounded = new NearbyBlockQuery(new Vec3(center.x(), center.y(), center.z()), 12,
                ProgramReach.query(player).resolve(), 37);
        check(bounded.find(player.level(), (_, _) -> true).equals(selection.values().subList(0, 37)),
                "A capped query must retain the nearest centers in the same order");
    }

    private static void check(boolean valid, String detail) {
        if (!valid) throw new IllegalStateException(detail);
    }
}
