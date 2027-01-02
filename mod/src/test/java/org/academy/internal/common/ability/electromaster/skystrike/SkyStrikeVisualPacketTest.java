package org.academy.internal.common.ability.electromaster.skystrike;

import io.netty.buffer.Unpooled;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.network.AcademyStreamCodecs;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SkyStrikeVisualPacketTest {
    @Test
    void codecRoundTripsImpactSeedAndProfile() {
        var expected = new SkyStrikeVisualPacket(
                new Vec3(12.25, 80.0, -41.75),
                0x1234_5678_9abcL,
                SkyStrikeProfile.THUNDERCLAP, 21f
        );
        var buffer = Unpooled.buffer();

        SkyStrikeVisualPacket.CODEC.encode(buffer, expected);
        var decoded = SkyStrikeVisualPacket.CODEC.decode(buffer);

        assertEquals(expected.impact(), decoded.impact());
        assertEquals(expected.seed(), decoded.seed());
        assertEquals(expected.profile(), decoded.profile());
        assertEquals(21f, decoded.radius());
    }

    @Test
    void unknownProfileFallsBackToLightweightStorm() {
        var buffer = Unpooled.buffer();
        AcademyStreamCodecs.VEC3.encode(buffer, Vec3.ZERO);
        AcademyStreamCodecs.LONG.encode(buffer, 9L);
        buffer.writeByte(127);

        var decoded = SkyStrikeVisualPacket.CODEC.decode(buffer);

        assertEquals(SkyStrikeProfile.LIGHTNING_STORM, decoded.profile());
        assertEquals(decoded.profile().ringEndRadius(), decoded.radius());
    }
}
