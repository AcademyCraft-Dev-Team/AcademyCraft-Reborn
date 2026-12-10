package org.academy.internal.client.validation;

import com.mojang.serialization.JsonOps;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.StairsShape;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.api.server.ability.meltdowner.BeamMeltEffects;
import org.academy.internal.common.erosion.BeamErosion;
import org.academy.internal.common.erosion.ErodedBlocks;
import org.academy.mixin.common.AbstractArrowVectorAccessor;

import java.util.ArrayList;
import java.util.Map;

final class StairErosionChecks {
    private static Arrow bore, gap, rim;

    private StairErosionChecks() {}

    static void setup(ServerLevel level, ServerPlayer player, BlockPos wall) {
        var pos = wall.west(2);
        var origin = Vec3.atLowerCornerOf(pos);
        var straight = Blocks.BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.WEST);
        for (var facing : Direction.Plane.HORIZONTAL) for (var half : Half.values()) for (var corner : StairsShape.values()) {
            var state = straight.setValue(StairBlock.FACING, facing).setValue(StairBlock.HALF, half).setValue(StairBlock.SHAPE, corner);
            var mass = switch (corner) {
                case STRAIGHT -> 3072;
                case OUTER_LEFT, OUTER_RIGHT -> 2560;
                case INNER_LEFT, INNER_RIGHT -> 3584;
            };
            var coords = new Vec3(.5, half == Half.BOTTOM ? .25 : .75, .5);
            var edit = BeamErosion.plan(level, pos, state, origin.add(coords), origin.add(coords), .125);
            check(edit != null && edit.next().solid().count() + edit.next().melted() == mass, "stair mass "+state);
            var boxes = state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).toAabbs();
            for (int x=0; x<16; x++) for (int y=0; y<16; y++) for (int z=0; z<16; z++) {
                var center = new Vec3((x+.5)/16., (y+.5)/16., (z+.5)/16.);
                boolean occupied = center.distanceToSqr(coords) > .125*.125 && boxes.stream().anyMatch(b -> b.contains(center));
                if (edit.next().solid().solid(x,y,z) != occupied) throw new IllegalStateException("wrong stair voxel "+state);
            }
            int limit = (4*mass + 4)/5;
            check(!new ErodedBlocks.Cell(state, MaterialGrid.EMPTY, limit-1).collapses()
                    && new ErodedBlocks.Cell(state, MaterialGrid.EMPTY, limit).collapses(), "stair threshold "+state);
        }

        level.setBlockAndUpdate(pos, straight);
        var along = origin.add(.25, .75, -.2);
        var empty = along.add(.5, 0, 0);
        beam(level, player, empty);
        check(ErodedBlocks.at(level, pos) == null, "stair opening received beam damage");
        beam(level, player, along);
        var first = ErodedBlocks.at(level, pos);
        check(first != null && first.melted() == 512, "stair bore");
        var neighbor = pos.west();
        var turn = straight.setValue(StairBlock.FACING, Direction.SOUTH);
        level.setBlockAndUpdate(neighbor, turn);
        var outer = ErodedBlocks.at(level, pos);
        check(outer.state().getValue(StairBlock.SHAPE) == StairsShape.OUTER_LEFT
                        && outer.hiddenMissing().count() == 256 && outer.melted() == first.melted()
                        && outer.referenceVolume() == 3072, "native outer stair update lost the hidden bore");
        var data = new ErodedBlocks.ChunkData(Map.of(pos.asLong(), outer), 0);
        var ops = level.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        var encoded = ErodedBlocks.ChunkData.CODEC.encodeStart(ops, data).getOrThrow();
        var restored = ErodedBlocks.ChunkData.CODEC.parse(ops, encoded).getOrThrow().cells().get(pos.asLong());
        check(restored.hiddenMissing().faces().equals(outer.hiddenMissing().faces()) && restored.referenceVolume() == 3072,
                "stair persistence lost hidden material");
        ErodedBlocks.put(level, pos, restored);
        level.removeBlock(neighbor, false);
        var returned = ErodedBlocks.at(level, pos);
        check(returned.state() == straight && returned.solid().faces().equals(first.solid().faces()),
                "corner round trip repaired the bore");
        beam(level, player, along);
        check(ErodedBlocks.at(level, pos) == returned, "repeated stair bore charged damage twice");
        bore = arrow(level, along.add(0, 0, -.8));
        gap = arrow(level, empty.add(0, 0, -.8));
        rim = arrow(level, origin.add(.25, .485, -1));
    }

    private static void beam(ServerLevel level, ServerPlayer player, Vec3 start) {
        BeamMeltEffects.perforate(level, player, start, start.add(0,0,1.4), 3f/16, 4);
    }

    private static Arrow arrow(ServerLevel level, Vec3 start) {
        var arrow = EntityTypes.ARROW.create(level, EntitySpawnReason.TRIGGERED);
        arrow.setNoGravity(true);
        arrow.setPos(start);
        arrow.setDeltaMovement(0,0,.8);
        level.addFreshEntity(arrow);
        return arrow;
    }

    static void arrows(BlockPos pos) {
        check(bore.getZ() > pos.getZ()+1 && gap.getZ() > pos.getZ()+1, "stair blocked arrow in bore or gap");
        check(rim.getZ() < pos.getZ()+1 && ((AbstractArrowVectorAccessor)rim).academy$isInGround(), "stair rim missed arrow");
    }

    static void collapse(ServerLevel level, ServerPlayer player, BlockPos pos) {
        var stair = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.WEST);
        level.setBlockAndUpdate(pos, stair);
        level.setBlockAndUpdate(pos.west(), stair.setValue(StairBlock.FACING, Direction.NORTH));
        var corner = level.getBlockState(pos);
        check(corner.getValue(StairBlock.SHAPE) == StairsShape.OUTER_RIGHT, "missing outer corner for drop check");
        var remaining = MaterialGrid.box(0, 0, 0, 16, 2, 16).union(MaterialGrid.box(0, 2, 0, 1, 3, 1));
        var cell = new ErodedBlocks.Cell(corner, remaining, BeamErosion.original(corner).count() - remaining.count());
        ErodedBlocks.put(level, pos, cell);
        check(cell.melted() == 2047 && !cell.collapses(), "outer stair below threshold");
        var start = Vec3.atLowerCornerOf(pos).add(.5, .0625, -.2);
        beam(level, player, start);
        check(level.getBlockState(pos).isAir() && ErodedBlocks.at(level,pos) == null, "outer stair did not collapse");
        beam(level, player, start);
        int drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(1)).stream()
                .filter(item -> item.getItem().is(Blocks.OAK_STAIRS.asItem())).mapToInt(item -> item.getItem().getCount()).sum();
        check(drops == 1, "outer stair drop count "+drops);
    }

    static boolean mesh(Minecraft mc, BlockPos pos) {
        var state = mc.level.getBlockState(pos);
        var parts = new ArrayList<BlockStateModelPart>();
        mc.getModelManager().getBlockStateModelSet().get(state).collectParts(mc.level, pos, state, RandomSource.create(0), parts);
        boolean rimVisible = false;
        for (var part : parts) for (var quad : part.getQuads(null)) {
            long a = quad.packedUV0(), b = quad.packedUV1(), d = quad.packedUV3();
            double area = (UVPair.unpackU(b)-UVPair.unpackU(a)) * (UVPair.unpackV(d)-UVPair.unpackV(a))
                    - (UVPair.unpackV(b)-UVPair.unpackV(a)) * (UVPair.unpackU(d)-UVPair.unpackU(a));
            if (Math.abs(area) < 1e-12) return false;
            if (quad.direction() != Direction.NORTH) continue;
            var front = new net.minecraft.world.phys.AABB(new Vec3(quad.position0()), new Vec3(quad.position2()));
            if (front.inflate(.0001).contains(.25,.75,front.minZ)) return false;
            if (front.inflate(.0001).contains(.25,.485,front.minZ)) rimVisible = true;
        }
        return rimVisible;
    }

    private static void check(boolean value, String message) {
        if (!value) throw new IllegalStateException(message);
    }
}
