package org.academy.addon.common.world.level.block.entity;

import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import org.academy.addon.common.darkmatter.DarkmatterBlockProfile;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class RealShapingOriginsTest {
    @Test
    void chunkRoundTripPreservesMultipartIdentityAndRefundFlag() {
        long first = new BlockPos(-17, -12, 31).asLong();
        long second = new BlockPos(-17, -11, 31).asLong();
        var origin = new RealShapingOrigins.Origin(UUID.randomUUID(), UUID.randomUUID(),
                DarkmatterBlockProfile.DEFAULT, Identifier.withDefaultNamespace("oak_door"), List.of(first, second), true);
        var chunk = Map.of(first, origin, second, origin);
        var encoded = RealShapingOrigins.CODEC.encodeStart(JsonOps.INSTANCE, chunk).getOrThrow();
        assertEquals(chunk, RealShapingOrigins.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow());
    }

    @Test
    void absentRefundAndPartFieldsMeanAnUnclaimedSingleBlock() {
        var origin = new RealShapingOrigins.Origin(UUID.randomUUID(), UUID.randomUUID(),
                DarkmatterBlockProfile.DEFAULT, Identifier.withDefaultNamespace("sand"), List.of(), false);
        var codec = RealShapingOrigins.Origin.CODEC;
        var encoded = codec.encodeStart(JsonOps.INSTANCE, origin).getOrThrow().getAsJsonObject();
        assertFalse(encoded.has("refunded"));
        assertFalse(encoded.has("parts"));
        assertEquals(origin, codec.parse(JsonOps.INSTANCE, encoded).getOrThrow());
    }
}
