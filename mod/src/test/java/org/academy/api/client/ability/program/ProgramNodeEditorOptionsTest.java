package org.academy.api.client.ability.program;

import com.google.gson.JsonPrimitive;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProgramNodeEditorOptionsTest {
    @Test
    void registrationSuppliesLiteralPlayerSpecificChoicesAndCanBeRemoved() {
        var node = ResourceLocation.fromNamespaceAndPath("test", "learned_method");
        try (var ignoredRegistration = ProgramNodeEditorOptions.register(node, (field, current) ->
                field.equals("binding")
                        ? List.of(new ProgramNodeEditorOptions.Option(
                        new JsonPrimitive("method-1"), Component.literal("Entity.getX()")))
                        : List.of())) {
            var options = ProgramNodeEditorOptions.options(
                    node, "binding", new JsonPrimitive("unselected"));
            assertEquals(1, options.size());
            assertEquals("method-1", options.getFirst().value().getAsString());
            assertEquals("Entity.getX()", options.getFirst().label().getString());
        }

        assertTrue(ProgramNodeEditorOptions.options(
                node, "binding", new JsonPrimitive("unselected")).isEmpty());
    }
}
