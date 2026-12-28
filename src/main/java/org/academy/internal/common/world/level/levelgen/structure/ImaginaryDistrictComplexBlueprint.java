package org.academy.internal.common.world.level.levelgen.structure;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/** Projects the room template voxels into quartz floor levels and phase-iron architecture. */
final class ImaginaryDistrictComplexBlueprint {
    private final Map<ChunkPos, List<Column>> chunks;

    private ImaginaryDistrictComplexBlueprint(Map<ChunkPos, List<Column>> chunks) {
        this.chunks = Map.copyOf(chunks);
    }

    static BoundingBox bounds(ImaginaryDistrictLayout.Plan plan, BlockPos origin) {
        var court = ImaginaryDistrictFragmentLayout.bounds(origin);
        var boxes = new ArrayList<BoundingBox>();
        boxes.add(court);
        for (var piece : plan.pieces()) {
            var module = piece.module();
            boxes.add(BoundingBox.fromCorners(piece.placementOrigin(),
                    piece.placementOrigin().offset(
                            new BlockPos(module.width - 1, module.height - 1, module.length - 1).rotate(piece.rotation()))));
        }
        return BoundingBox.encapsulatingBoxes(boxes).orElseThrow();
    }

    static Optional<ImaginaryDistrictComplexBlueprint> bake(
            ImaginaryDistrictLayout.Plan plan, BlockPos origin, long seed,
            Function<ImaginaryDistrictLayout.Module, Optional<CompoundTag>> templates
    ) {
        var columns = new HashMap<BlockPos, Column>();
        for (var piece : plan.pieces()) {
            var size = piece.module();
            var template = templates.apply(size).orElse(null);
            if (template == null || !appendRoom(columns, piece, template)) {
                return Optional.empty();
            }
        }
        var hall = plan.pieces().get(1);
        appendPassage(columns, hall, 1);
        appendPassage(columns, hall, -1);
        appendCourt(columns, origin, seed);

        var chunks = new HashMap<ChunkPos, List<Column>>();
        columns.values().stream().sorted(Comparator.comparing(Column::floor))
                .forEach(column -> {
                    var pos = column.floor();
                    var chunk = new ChunkPos(pos.getX() >> 4, pos.getZ() >> 4);
                    chunks.computeIfAbsent(chunk, ignored -> new ArrayList<>()).add(column);
                });
        chunks.replaceAll((ignored, slice) -> List.copyOf(slice));
        return Optional.of(new ImaginaryDistrictComplexBlueprint(chunks));
    }

    List<Column> slice(ChunkPos chunk) {
        return chunks.getOrDefault(chunk, List.of());
    }

    private static boolean appendRoom(Map<BlockPos, Column> columns, ImaginaryDistrictLayout.Piece piece,
                                      CompoundTag tag) {
        var module = piece.module();
        var size = tag.getListOrEmpty("size");
        if (size.getIntOr(0, 0) != module.width || size.getIntOr(1, 0) != module.height
                || size.getIntOr(2, 0) != module.length) return false;

        // Retain the first palette's voxel geometry without importing machinery or block-entity data.
        var palette = tag.getList("palettes").map(palettes -> palettes.getListOrEmpty(0))
                .orElseGet(() -> tag.getListOrEmpty("palette"));
        var solid = new boolean[palette.size()];
        var stair = new boolean[palette.size()];
        for (int i = 0; i < palette.size(); i++) {
            var name = palette.getCompoundOrEmpty(i).getStringOr("Name", "");
            solid[i] = switch (name) {
                case "", "minecraft:air", "minecraft:cave_air", "minecraft:void_air", "minecraft:structure_void" -> false;
                default -> true;
            };
            stair[i] = name.endsWith("_stairs");
        }

        var floors = new boolean[module.width][module.length];
        var stairs = new boolean[module.width][module.length];
        var masks = new int[module.width][module.length];
        for (var block : tag.getListOrEmpty("blocks").compoundStream().toList()) {
            var position = block.getListOrEmpty("pos");
            int x = position.getIntOr(0, -1);
            int y = position.getIntOr(1, -1);
            int z = position.getIntOr(2, -1);
            int state = block.getIntOr("state", -1);
            if (x < 0 || x >= module.width || z < 0 || z >= module.length || y < 0 || y >= module.height
                    || state < 0 || state >= solid.length) return false;
            if (!solid[state]) continue;
            int elevation = y - module.floorAt(z);
            if (elevation == 0) {
                floors[x][z] = true;
                stairs[x][z] = stair[state];
            } else if (elevation > 0) {
                masks[x][z] |= 1 << elevation;
            }
        }

        boolean foundFloor = false;
        for (int x = 0; x < module.width; x++) {
            for (int z = 0; z < module.length; z++) {
                if (!floors[x][z]) continue;
                var pos = piece.placementOrigin().offset(new BlockPos(x, module.floorAt(z), z).rotate(piece.rotation()));
                var facing = stairs[x][z] ? piece.rotation().rotate(Direction.SOUTH) : null;
                int clearance = Math.max(5, Integer.SIZE - 1 - Integer.numberOfLeadingZeros(masks[x][z]));
                columns.put(columnKey(pos), new Column(pos, clearance, masks[x][z], facing, 0));
                foundFloor = true;
            }
        }
        return foundFloor;
    }

    private static void appendPassage(Map<BlockPos, Column> columns, ImaginaryDistrictLayout.Piece hall, int side) {
        for (int step = 4; step < 12; step++) {
            for (int dz = -2; dz <= 2; dz++) {
                var floor = hall.at(step * side, 0, 8 + dz);
                var key = columnKey(floor);
                if (step == 4) {
                    var socket = columns.get(key);
                    if (socket != null && Math.abs(dz) <= 1) {
                        columns.put(key, new Column(floor, socket.clearance(), socket.ironMask() & ~0b1110, null, 0));
                    }
                    continue;
                }
                int arch = (1 << 4) | (1 << 5);
                int iron = Math.abs(dz) == 2 ? arch | 0b1110 : arch;
                columns.put(key, new Column(floor, 5, iron, null, 0));
            }
        }
    }

    private static void appendCourt(Map<BlockPos, Column> columns, BlockPos origin, long seed) {
        var court = new ImaginaryDistrictFragmentLayout(seed);
        for (int x = 0; x < ImaginaryDistrictFragmentLayout.CORE_SIZE; x++) {
            for (int z = 0; z < ImaginaryDistrictFragmentLayout.CORE_SIZE; z++) {
                var floor = origin.offset(x, 0, z);
                var key = columnKey(floor);
                var prior = columns.getOrDefault(key, new Column(floor, 0, 0, null, 0));
                int depth = prior.ironAt(1) || prior.stairs() != null ? 0 : court.poolDepth(x, z);
                columns.put(key, new Column(prior.floor(), Math.max(prior.clearance(), court.clearance(x, z)),
                        prior.ironMask(), prior.stairs(), depth));
            }
        }
    }

    private static BlockPos columnKey(BlockPos pos) {
        return new BlockPos(pos.getX(), 0, pos.getZ());
    }

    record Column(BlockPos floor, int clearance, int ironMask, @Nullable Direction stairs, int poolDepth) {
        boolean ironAt(int elevation) {
            return (ironMask & (1 << elevation)) != 0;
        }
    }
}
