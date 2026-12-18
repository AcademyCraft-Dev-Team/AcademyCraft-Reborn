package org.academy.internal.common.network.misaka;

import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.common.network.SubLevelInteractPacket;
import org.academy.internal.common.sublevel.SubLevelId;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;

class MisakaAllocationPacketBoundsTest {
    @Test
    void deviceAllocationRejectsNegativeExcessiveOrTruncatedCount() {
        var negative = Unpooled.buffer();
        ByteBufCodecs.VAR_INT.encode(negative, -1);
        assertThrows(IllegalArgumentException.class, () -> SetMisakaDeviceAllocationPacket.CODEC.decode(negative));

        var huge = Unpooled.buffer();
        ByteBufCodecs.VAR_INT.encode(huge, 1_000_000);
        assertThrows(IllegalArgumentException.class, () -> SetMisakaDeviceAllocationPacket.CODEC.decode(huge));

        var truncated = Unpooled.buffer();
        ByteBufCodecs.VAR_INT.encode(truncated, 10);
        assertThrows(IllegalArgumentException.class, () -> SetMisakaDeviceAllocationPacket.CODEC.decode(truncated));
    }

    @Test
    void networkAllocationRejectsNegativeExcessiveOrTruncatedCount() {
        var id = UUID.randomUUID();

        var negative = Unpooled.buffer();
        MisakaPacketCodecs.encodeUuid(negative, id);
        ByteBufCodecs.VAR_INT.encode(negative, -1);
        assertThrows(IllegalArgumentException.class, () -> SetMisakaNetworkAllocationPacket.CODEC.decode(negative));

        var huge = Unpooled.buffer();
        MisakaPacketCodecs.encodeUuid(huge, id);
        ByteBufCodecs.VAR_INT.encode(huge, 1_000_000);
        assertThrows(IllegalArgumentException.class, () -> SetMisakaNetworkAllocationPacket.CODEC.decode(huge));

        var truncated = Unpooled.buffer();
        MisakaPacketCodecs.encodeUuid(truncated, id);
        ByteBufCodecs.VAR_INT.encode(truncated, 5);
        assertThrows(IllegalArgumentException.class, () -> SetMisakaNetworkAllocationPacket.CODEC.decode(truncated));
    }

    @Test
    void subLevelInteractRejectsNonFiniteCoordinates() {
        var buf = Unpooled.buffer();
        var packet = new SubLevelInteractPacket(
                new SubLevelId(UUID.randomUUID()),
                BlockPos.ZERO,
                Direction.UP,
                new Vec3(Double.NaN, 0.0, 0.0),
                InteractionHand.MAIN_HAND,
                SubLevelInteractPacket.Action.USE
        );
        SubLevelInteractPacket.CODEC.encode(buf, packet);
        assertThrows(IllegalArgumentException.class, () -> SubLevelInteractPacket.CODEC.decode(buf));
    }
}
