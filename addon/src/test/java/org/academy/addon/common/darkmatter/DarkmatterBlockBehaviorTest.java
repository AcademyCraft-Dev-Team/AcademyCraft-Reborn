package org.academy.addon.common.darkmatter;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class DarkmatterBlockBehaviorTest {
    @Test
    void legacyTemplateKeepsGlintWhilePlainBlocksStayUnlit() {
        var legacy = JsonParser.parseString("""
                {"template":"minecraft:tnt"}
                """);
        assertTrue(DarkmatterBlockBehavior.CODEC.parse(JsonOps.INSTANCE, legacy).getOrThrow().glint());
        assertFalse(DarkmatterBlockBehavior.NONE.glint());
    }

    @Test
    void olderShapedItemsKeepTheirPhysicsAndDefaultBehavior() {
        var legacy = JsonParser.parseString("""
                {"hardness":12.5,"explosion_resistance":180,"gravity":true}
                """);
        assertEquals(new DarkmatterBlockProfile(12.5f, 180, true),
                DarkmatterBlockProfile.CODEC.parse(JsonOps.INSTANCE, legacy).getOrThrow());
    }

    @Test
    void shapingPacketAndSavedProfileRoundTripIndependentAccessRules() {
        var listed = new UUID(0, 1);
        var other = new UUID(0, 2);
        var behavior = new DarkmatterBlockBehavior(Optional.of(ResourceLocation.parse("minecraft:stone_slab")), 4,
                Optional.of("placed"), DarkmatterBlockBehavior.Trigger.PLACE.mask(), 20,
                DarkmatterBlockBehavior.Effect.FRACTAL, new DarkmatterBlockBehavior.AccessRule(false, List.of(listed)),
                new DarkmatterBlockBehavior.AccessRule(true, List.of(listed)), DarkmatterBlockBehavior.Funding.ENDPOINT,
                false, false, false);
        var profile = new DarkmatterBlockProfile(15, 50, false, behavior);
        var packet = Unpooled.buffer();
        try {
            DarkmatterBlockProfile.STREAM_CODEC.encode(packet, profile);
            assertEquals(profile, DarkmatterBlockProfile.STREAM_CODEC.decode(packet));
            assertFalse(packet.isReadable());
        } finally {
            packet.release();
        }
        var saved = DarkmatterBlockProfile.CODEC.encodeStart(JsonOps.INSTANCE, profile).getOrThrow();
        assertEquals(profile, DarkmatterBlockProfile.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow());
        assertTrue(behavior.passage().permits(listed));
        assertFalse(behavior.visibility().permits(listed));
        assertFalse(behavior.passage().permits(other));
        assertTrue(behavior.visibility().permits(other));
        assertTrue(behavior.listensTo(DarkmatterBlockBehavior.Trigger.PLACE));
        assertFalse(behavior.listensTo(DarkmatterBlockBehavior.Trigger.STEP));
    }
}
