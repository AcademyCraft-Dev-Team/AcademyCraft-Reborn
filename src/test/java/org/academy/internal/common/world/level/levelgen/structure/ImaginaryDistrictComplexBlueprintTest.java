package org.academy.internal.common.world.level.levelgen.structure;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import static org.academy.internal.common.world.level.levelgen.structure.ImaginaryDistrictComplexBlueprint.Column;
import static org.academy.internal.common.world.level.levelgen.structure.ImaginaryDistrictLayout.Module;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ImaginaryDistrictComplexBlueprintTest {
    @Test
    void packagedTemplatesConnectEveryRoomInAllRotations() throws IOException {
        var templates = loadTemplates();
        var covered = new EnumMap<Module, EnumSet<Rotation>>(Module.class);
        var origin = new BlockPos(-32, -37, 64);
        for (long sample = 1; sample < 128; sample++) {
            long seed = sample * 0x9E3779B97F4A7C15L;
            var plan = ImaginaryDistrictLayout.complex(origin.offset(8, 0, 8), seed);
            var pieces = plan.pieces();
            var connector = pieces.get(2);
            if (!covered.computeIfAbsent(connector.module(), ignored -> EnumSet.noneOf(Rotation.class))
                    .add(connector.rotation())) continue;

            var blueprint = ImaginaryDistrictComplexBlueprint.bake(plan, origin, seed,
                    module -> Optional.ofNullable(templates.get(module))).orElseThrow();
            var bounds = ImaginaryDistrictComplexBlueprint.bounds(plan, origin);
            var columns = new HashMap<BlockPos, Column>();
            int loadedSlices = 0;
            for (int cz = bounds.minZ() >> 4; cz <= bounds.maxZ() >> 4; cz++) {
                for (int cx = bounds.minX() >> 4; cx <= bounds.maxX() >> 4; cx++) {
                    var slice = blueprint.slice(new ChunkPos(cx, cz));
                    if (!slice.isEmpty()) loadedSlices++;
                    for (var column : slice) {
                        var pos = column.floor();
                        assertEquals(cx, pos.getX() >> 4);
                        assertEquals(cz, pos.getZ() >> 4);
                        assertTrue(bounds.isInside(pos.below(column.poolDepth())));
                        assertTrue(bounds.isInside(pos.above(column.clearance())));
                        assertNull(columns.put(key(pos), column));
                    }
                }
            }
            assertTrue(loadedSlices >= 10);
            assertTrue(columns.values().stream().anyMatch(column -> column.stairs() != null));
            assertTrue(columns.values().stream().filter(column -> column.poolDepth() > 0).count() >= 10);
            assertEquals(origin.offset(8, 0, 8), pieces.get(3).at(0, 0, Module.FIELD.length / 2));
            assertEquals(EnumSet.of(Module.ENTRANCE, Module.HALL, connector.module(), Module.FIELD,
                            Module.DORMITORY, Module.OBSERVATION, Module.MAINTENANCE),
                    EnumSet.copyOf(pieces.stream().map(ImaginaryDistrictLayout.Piece::module).toList()));

            var entrance = pieces.getFirst().at(0, 0, 0);
            Set<BlockPos> reachable = walkableFrom(entrance, columns);
            for (var piece : pieces) {
                var doorway = columns.get(key(piece.front()));
                assertNotNull(doorway, piece.module().name());
                assertFalse(doorway.ironAt(1), piece.module().name());
                assertFalse(doorway.ironAt(2), piece.module().name());
                assertTrue(reachable.contains(key(piece.front())), piece.module().name());
            }
            for (var socket : plan.pods()) {
                assertTrue(reachable.contains(key(socket.relative(plan.podFacing(), 2))), "Dormitory aisle");
            }
            if (covered.size() == 2 && covered.values().stream().allMatch(rotations -> rotations.size() == 4)) break;
        }
        assertEquals(Set.of(Module.RAMP, Module.STAIR), covered.keySet());
        assertTrue(covered.values().stream().allMatch(rotations -> rotations.size() == 4));
    }

    private static EnumMap<Module, CompoundTag> loadTemplates() throws IOException {
        var templates = new EnumMap<Module, CompoundTag>(Module.class);
        for (var module : Module.values()) {
            String path = "/data/academy/structure/" + module.id.getPath() + ".nbt";
            try (var stream = ImaginaryDistrictComplexBlueprintTest.class.getResourceAsStream(path)) {
                assertNotNull(stream, path);
                templates.put(module, NbtIo.readCompressed(stream, NbtAccounter.create(4_000_000)));
            }
        }
        return templates;
    }

    private static Set<BlockPos> walkableFrom(BlockPos start, HashMap<BlockPos, Column> columns) {
        var visited = new HashSet<BlockPos>();
        var pending = new ArrayDeque<BlockPos>();
        visited.add(key(start));
        pending.add(key(start));
        while (!pending.isEmpty()) {
            var pos = pending.removeFirst();
            var from = columns.get(pos);
            for (var direction : Direction.Plane.HORIZONTAL) {
                var next = pos.relative(direction);
                var column = columns.get(next);
                if (column == null || column.poolDepth() != 0 || column.ironAt(1) || column.ironAt(2)
                        || Math.abs(column.floor().getY() - from.floor().getY()) > 1 || !visited.add(next)) continue;
                pending.addLast(next);
            }
        }
        return visited;
    }

    private static BlockPos key(BlockPos pos) {
        return new BlockPos(pos.getX(), 0, pos.getZ());
    }
}
