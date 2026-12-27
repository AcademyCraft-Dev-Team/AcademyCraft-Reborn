package org.academy.internal.common.network;

import org.academy.api.common.network.AcademyStreamCodecs;
import io.netty.buffer.Unpooled;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.effect.CutPlane;
import org.academy.api.common.effect.EntityCutEffectRequest;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class EntityCutEffectPacketTest {
    @Test
    void allPhasesPreserveIdentityDimensionPlaneAndExpiry() {
        for (var phase : EntityCutEffectRequest.Phase.values()) {
            var request = new EntityCutEffectRequest(UUID.randomUUID(), UUID.randomUUID(),
                    ResourceLocation.parse("minecraft:the_nether"), 42, phase,
                    new CutPlane(new Vec3(12.5, 70, -4), new Vec3(0, 1, 0)), 5000);
            var buffer = Unpooled.buffer();
            try {
                EntityCutEffectPacket.CODEC.encode(buffer, new EntityCutEffectPacket(request));
                assertEquals(request, EntityCutEffectPacket.CODEC.decode(buffer).request());
                assertEquals(0, buffer.readableBytes());
            } finally {
                buffer.release();
            }
        }
    }

    @Test
    void malformedPhaseIsRejectedInsteadOfBecomingADeathCommit() {
        var buffer = Unpooled.buffer();
        try {
            buffer.writeZero(32);
            ResourceLocation.STREAM_CODEC.encode(buffer, ResourceLocation.parse("minecraft:overworld"));
            buffer.writeInt(42).writeByte(255);
            assertThrows(IllegalArgumentException.class, () -> EntityCutEffectPacket.CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
    }

    @Test
    void malformedPlaneCannotReachTheRenderer() {
        var buffer = Unpooled.buffer();
        try {
            buffer.writeZero(32);
            ResourceLocation.STREAM_CODEC.encode(buffer, ResourceLocation.parse("minecraft:overworld"));
            buffer.writeInt(42).writeByte(EntityCutEffectRequest.Phase.COMMIT.ordinal());
            AcademyStreamCodecs.VEC3.encode(buffer, Vec3.ZERO);
            AcademyStreamCodecs.VEC3.encode(buffer, Vec3.ZERO);
            buffer.writeLong(5000);
            assertThrows(IllegalArgumentException.class, () -> EntityCutEffectPacket.CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
    }
}
