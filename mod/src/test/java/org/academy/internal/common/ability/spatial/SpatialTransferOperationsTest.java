package org.academy.internal.common.ability.spatial;

import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.Rotation;
import org.academy.api.server.ability.spatial.BlockSpatialTransfers;
import org.academy.api.server.ability.spatial.SpatialTransferOperations;
import org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferPackets;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.academy.api.server.ability.spatial.SpatialTransferOperations.Kind.BLOCKS;
import static org.academy.api.server.ability.spatial.SpatialTransferOperations.Kind.ENTITY;
import static org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferData.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SpatialTransferOperationsTest {
    @Test
    void translatingEitherHalfPreservesTheOffsetOfEveryAssociatedBlock() {
        var level = ResourceKey.create(Registries.DIMENSION, Identifier.parse("minecraft:overworld"));
        var selected = new BlockPos(-12, 64, 21);
        var offset = new BlockPos(8, -3, -6);
        var request = new BlockSpatialTransfers.Request(level, List.of(selected), level, selected.offset(offset), Rotation.NONE);
        for (var partner : List.of(selected.below(), selected.above(), selected.west(), selected.east(),
                selected.north(), selected.south())) {
            var cells = List.of(selected, partner);
            var origin = BlockTransferRuntime.minimum(cells);
            var aligned = BlockTransferRuntime.alignTranslation(request, origin);
            for (var cell : cells) {
                assertEquals(cell.offset(offset), aligned.anchor().offset(cell.subtract(origin)));
            }
        }
    }

    @Test
    void pricesMatchDimensionCooperationAndBlockCount() {
        assertEquals(new SpatialTransferOperations.Quote(100, 30, 8), SpatialTransferOperations.quote(ENTITY, 1, false, false, false));
        assertEquals(new SpatialTransferOperations.Quote(200, 60, 16), SpatialTransferOperations.quote(ENTITY, 1, true, false, true));
        assertEquals(new SpatialTransferOperations.Quote(240, 80, 20), SpatialTransferOperations.quote(ENTITY, 1, false, true, false));
        assertEquals(new SpatialTransferOperations.Quote(360, 110, 30), SpatialTransferOperations.quote(ENTITY, 1, true, true, true));
        assertEquals(new SpatialTransferOperations.Quote(464, 28, 8), SpatialTransferOperations.quote(BLOCKS, 64, false, false, false));
        assertEquals(new SpatialTransferOperations.Quote(692, 66, 16), SpatialTransferOperations.quote(BLOCKS, 64, true, false, true));
        assertThrows(IllegalArgumentException.class, () -> SpatialTransferOperations.quote(BLOCKS, 65, false, false, false));
    }

    @Test
    void boundedSettingsRejectMalformedWireAndPersistentValues() {
        var point = new Point("minecraft:overworld", 1, 100, 2);
        assertThrows(IllegalArgumentException.class, () -> new Point("BAD ID", 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new Point("minecraft:overworld", Double.NaN, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new Settings(Mode.FETCH, Target.BLOCKS, point, 5, 1, 1, 0, 3, 0, 0, null, null));
        assertThrows(IllegalArgumentException.class, () -> new Settings(Mode.FETCH, Target.ENTITY, point, 1, 1, 1, 0, 8, 1, 0, null, null));
        var invalid = JSON.toJson(Settings.defaults(point)).replace("\"forward\":3.0", "\"forward\":9.0");
        assertThrows(RuntimeException.class, () -> JSON.fromJson(invalid, Settings.class));
    }

    @Test
    void commandAndFullPreviewRoundTripPreserveOperationTokens() {
        var point = new Point("minecraft:overworld", 1, 100, 2);
        var id = UUID.randomUUID();
        var target = UUID.randomUUID();
        var command = new ZeroDimensionTransferPackets.Command(ZeroDimensionTransferPackets.Action.SELECT,
                Settings.defaults(point), "", -1, id, target);
        var buffer = Unpooled.buffer();
        try {
            ZeroDimensionTransferPackets.Request.CODEC.encode(buffer, new ZeroDimensionTransferPackets.Request(command));
            assertEquals(command, ZeroDimensionTransferPackets.Request.CODEC.decode(buffer).command);
            buffer.clear();
            var blocks = IntStream.range(0, 64).mapToObj(index -> new Point(
                    "minecraft:overworld", index % 4, 100 + Math.floorDiv(index, 16), Math.floorDiv(index, 4) % 4)).toList();
            var session = new Session(id, SpatialTransferOperations.Status.READY, "ready", 0, point, point,
                    List.of(new SpatialTransferOperations.Candidate(target, "Target")), blocks, blocks,
                    SpatialTransferOperations.quote(BLOCKS, 64, false, false, false), target, new Box(0, 100, 0, 1, 102, 1));
            var state = new State(Settings.defaults(point), List.of(new Mark("Home", point)), List.of("minecraft:overworld"),
                    List.of("Friend"), 4, 1000, true, false, "ready", session);
            ZeroDimensionTransferPackets.Response.CODEC.encode(buffer, new ZeroDimensionTransferPackets.Response(state));
            assertEquals(state, ZeroDimensionTransferPackets.Response.CODEC.decode(buffer).state);
        } finally {
            buffer.release();
        }
    }
}
