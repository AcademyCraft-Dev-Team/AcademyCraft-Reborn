package org.academy.internal.common.network;

import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.structure.StructurePose;
import org.academy.internal.common.structure.space.NativeStructureView;
import org.academy.internal.common.sublevel.PlotPos;
import org.academy.internal.common.sublevel.SubLevelId;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class SubLevelInteractionPacketTest {
    private final SubLevelId id = SubLevelId.random();
    private final SubLevelViewVersion version = new SubLevelViewVersion(UUID.randomUUID(), 54);
    private final BlockPos cell = new BlockPos(-17, 4, 37);
    private final Vec3 point = Vec3.atCenterOf(cell).add(.1875, 0, 0);

    @Test
    void fullSnapshotAndBothHandsRetainTheObservedGeometry() {
        var buffer = Unpooled.buffer();
        try {
            var state = new SubLevelStatePacket(ResourceLocation.parse("minecraft:overworld"), id, new PlotPos(2, 1),
                    StructurePose.identity(new Vec3(17, 62, 400)), List.of(), NativeStructureView.EMPTY, false, true, version);
            SubLevelStatePacket.CODEC.encode(buffer, state);
            assertEquals(version, SubLevelStatePacket.CODEC.decode(buffer).version());
            for (var hand : InteractionHand.values())
                for (var action : SubLevelInteractPacket.Action.values()) {
                    var packet = new SubLevelInteractPacket(id, cell, Direction.WEST, point, hand, action, version);
                    SubLevelInteractPacket.CODEC.encode(buffer, packet);
                    var decoded = SubLevelInteractPacket.CODEC.decode(buffer);
                    assertEquals(version, decoded.version());
                    assertEquals(id, decoded.id());
                    assertEquals(point, decoded.point());
                    assertEquals(cell, decoded.local());
                    assertEquals(Direction.WEST, decoded.face());
                    assertEquals(hand, decoded.hand());
                    assertEquals(action, decoded.action());
                }
        } finally {
            buffer.release();
        }
    }

    @Test
    void miningCarriesTheSameVersionAndRejectsUnexpectedBytesAndOffhand() {
        var buffer = Unpooled.buffer();
        try {
            for (var action : SubLevelMiningPacket.Action.values()) {
                var packet = new SubLevelMiningPacket(action, 7, id, cell, Direction.WEST, point,
                        InteractionHand.MAIN_HAND, true, version);
                SubLevelMiningPacket.CODEC.encode(buffer, packet);
                var decoded = SubLevelMiningPacket.CODEC.decode(buffer);
                assertEquals(version, decoded.version());
                assertEquals(point, decoded.point());
                assertEquals(7, decoded.requestId());
                assertEquals(action, decoded.action());
                assertTrue(decoded.inside());
                SubLevelMiningPacket.CODEC.encode(buffer, packet);
                buffer.writeByte(1);
                assertThrows(IllegalArgumentException.class, () -> SubLevelMiningPacket.CODEC.decode(buffer));
                buffer.clear();
            }
            SubLevelMiningPacket.CODEC.encode(buffer, new SubLevelMiningPacket(SubLevelMiningPacket.Action.START, 8,
                    id, cell, Direction.WEST, point, InteractionHand.OFF_HAND, false, version));
            assertThrows(IllegalArgumentException.class, () -> SubLevelMiningPacket.CODEC.decode(buffer));
            assertThrows(IllegalArgumentException.class, () -> new SubLevelViewVersion(UUID.randomUUID(), -1));
        } finally {
            buffer.release();
        }
    }
}
