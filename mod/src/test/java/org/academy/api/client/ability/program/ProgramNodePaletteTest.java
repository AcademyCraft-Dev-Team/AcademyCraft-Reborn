package org.academy.api.client.ability.program;

import com.google.gson.JsonObject;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ProgramNodePaletteTest {
    @Test
    void presetsFollowServerSnapshotAndOwnTheirConfiguration() {
        var id = Identifier.fromNamespaceAndPath("test", UUID.randomUUID().toString());
        var config = new JsonObject();
        config.addProperty("package_id", "one");
        var preset = new ProgramNodePalette.Preset(config, Component.literal("Named spell"));
        var current = new AtomicReference<>(List.of(preset));
        long before = ProgramNodePalette.registrationRevision();
        ProgramNodePalette.register(id, current::get);
        assertTrue(ProgramNodePalette.registrationRevision() > before);
        long registered = ProgramNodePalette.registrationRevision();
        config.addProperty("package_id", "forged");
        assertEquals("one", ProgramNodePalette.presets(id).getFirst().configuration().getAsJsonObject().get("package_id").getAsString());
        var label = ProgramNodePalette.label(id, preset.configuration());
        assertNotNull(label);
        assertEquals("Named spell", label.getString());
        current.set(List.of());
        assertEquals(registered, ProgramNodePalette.registrationRevision(),
                "A registration revision does not freeze the live supplier's values");
        assertTrue(ProgramNodePalette.presets(id).isEmpty());
        assertTrue(ProgramNodePalette.hasProvider(id));
        assertNull(ProgramNodePalette.label(id, preset.configuration()));
    }

    @Test
    void duplicateProvidersAreRejected() {
        var id = Identifier.fromNamespaceAndPath("test", UUID.randomUUID().toString());
        ProgramNodePalette.register(id, List::of);
        long registered = ProgramNodePalette.registrationRevision();
        assertThrows(IllegalStateException.class, () -> ProgramNodePalette.register(id, List::of));
        assertEquals(registered, ProgramNodePalette.registrationRevision());
    }
}
