package org.academy.internal.client.ability.program;

import com.google.gson.JsonPrimitive;
import org.academy.api.common.ability.program.ProgramValueTypes;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramNodeCatalog;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramNodeIds;
import org.academy.internal.common.ability.aeromanip.program.AeromanipProgramNodeCatalog;
import org.academy.internal.common.ability.aeromanip.program.AeromanipProgramNodeIds;
import org.academy.internal.common.ability.electromaster.program.ElectromasterProgramNodeCatalog;
import org.academy.internal.common.ability.electromaster.program.ElectromasterProgramNodeIds;
import org.academy.internal.common.ability.meltdowner.program.MeltdownerProgramNodeCatalog;
import org.academy.internal.common.ability.meltdowner.program.MeltdownerProgramNodeIds;
import org.academy.internal.common.ability.mentalout.precision.PrecisionGraph;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.internal.common.ability.program.registry.PrecisionProgramNodeIds;
import org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog;
import org.academy.internal.common.ability.teleport.program.TeleportProgramNodeCatalog;
import org.academy.internal.common.ability.teleport.program.TeleportProgramNodeIds;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProgramConfigurationOptionsTest {
    @Test
    void factorEntityFilterOffersCategoriesAndAcceptsAConnectedCategoryString() {
        var catalog = AbilityProgramDefinitions.mentalout().editorCatalog();
        var id = CommonProgramNodeIds.FACTOR_ENTITY_TYPE;
        var entry = catalog.entry(id);
        var configuration = entry.defaultConfiguration().getAsJsonObject();
        var options = ProgramConfigurationOptions.options(entry, "type", configuration.get("type"));
        assertEquals(List.of("any", "living", "player", "mob", "hostile", "animal", "friendly", "projectile", "item"),
                values(options));
        assertEquals("mob", ProgramConfigurationOptions.step(options, configuration.get("type"), 1).value().getAsString());
        assertEquals(ProgramValueTypes.FACTOR_COLLECTION, entry.defaultSchema().input("collection").orElseThrow().type());
        assertEquals(ProgramValueTypes.TEXT, entry.defaultSchema().input("type").orElseThrow().type());
        assertEquals("screen.academy.program.port.entity_kind", entry.portTranslationKey("type"));
        assertEquals("screen.academy.program.port.collection", entry.portTranslationKey("value"));
        configuration.addProperty("type", "minecraft:zombie");
        assertNull(catalog.schema(id, configuration));
        configuration.addProperty("type", "minecraft:player");
        assertEquals("player", catalog.normalizeConfiguration(id, configuration).getAsJsonObject().get("type").getAsString());
    }

    @Test
    void transferInspectorExposesDirectionAndBoundedBlockGeometry() {
        var catalog = AbilityProgramDefinitions.require(MeltdownerProgramNodeCatalog.MELTDOWNER).editorCatalog();
        for (var id : List.of(MeltdownerProgramNodeIds.BLOCK_TRANSFER, MeltdownerProgramNodeIds.ENTITY_TRANSFER)) {
            var entry = catalog.entry(id);
            var defaults = entry.defaultConfiguration().getAsJsonObject();
            assertEquals(false, defaults.get("fetch").getAsBoolean());
            assertEquals(List.of("false", "true"), values(ProgramConfigurationOptions.options(entry, "fetch", defaults.get("fetch"))));
            if (id.equals(MeltdownerProgramNodeIds.BLOCK_TRANSFER)) {
                for (var field : List.of("width", "height", "depth")) {
                    assertEquals(1, defaults.get(field).getAsInt());
                    assertEquals(List.of("1", "2", "3", "4"), values(ProgramConfigurationOptions.options(entry, field, defaults.get(field))));
                }
                assertEquals(List.of("0", "1", "2", "3"), values(ProgramConfigurationOptions.options(entry, "rotation", defaults.get("rotation"))));
            }
        }
    }

    @Test
    void structureOrientationModesUseStableFiniteOptionsInAllThreeCategories() {
        for (var category : List.of("accelerator", "electromaster", "aeromanip")) {
            var catalog = AbilityProgramDefinitions.require(
                    net.minecraft.resources.Identifier.parse("academy:" + category)).editorCatalog();
            var reset = catalog.entry(net.minecraft.resources.Identifier.parse(
                    "academy:program/" + category + "/action/structure/reset_orientation"));
            var spin = catalog.entry(net.minecraft.resources.Identifier.parse(
                    "academy:program/" + category + "/action/structure/spin"));
            assertEquals(List.of("capture_baseline", "world_up_keep_yaw", "nearest_grid_yaw"),
                    values(ProgramConfigurationOptions.options(reset, "reset_mode", new JsonPrimitive("world_up_keep_yaw"))));
            assertEquals(List.of("reject", "use_world_grid"), values(ProgramConfigurationOptions.options(
                    reset, "missing_baseline", new JsonPrimitive("reject"))));
            assertEquals(List.of("world", "local"), values(ProgramConfigurationOptions.options(
                    spin, "frame", new JsonPrimitive("world"))));
            assertEquals(List.of("brake", "release_inertia"), values(ProgramConfigurationOptions.options(
                    spin, "finish_mode", new JsonPrimitive("brake"))));
        }
    }

    @Test
    void numericKindsAndOperatorsUseFiniteStepOptions() {
        var catalog = AbilityProgramDefinitions.mentalout().editorCatalog();
        var arithmetic = catalog.entry(CommonProgramNodeIds.NUMERIC_ARITHMETIC);
        var comparison = catalog.entry(CommonProgramNodeIds.NUMERIC_COMPARE);

        assertEquals(
                List.of("integer", "big_integer", "float"),
                values(ProgramConfigurationOptions.options(
                        arithmetic, "type", new JsonPrimitive("integer")))
        );
        assertEquals(
                List.of("add", "subtract", "multiply", "divide", "integer_divide", "modulo", "power", "absolute"),
                values(ProgramConfigurationOptions.options(
                        arithmetic, "operator", new JsonPrimitive("add")))
        );
        assertEquals(
                List.of("equal", "less", "less_equal", "greater", "greater_equal"),
                values(ProgramConfigurationOptions.options(
                        comparison, "operator", new JsonPrimitive("equal")))
        );
        assertEquals(List.of("vector", "direction", "world_position"), values(
                ProgramConfigurationOptions.options(
                        catalog.entry(CommonProgramNodeIds.VEC3_OPERATION),
                        "type", new JsonPrimitive("direction"))));
        assertEquals(List.of(
                "dot", "cross", "add", "subtract", "scale", "length", "normalize"), values(
                ProgramConfigurationOptions.options(
                        catalog.entry(CommonProgramNodeIds.VEC3_OPERATION),
                        "operator", new JsonPrimitive("add"))));
        assertEquals(List.of("entity", "world_position", "block_position"), values(
                ProgramConfigurationOptions.options(
                        catalog.entry(CommonProgramNodeIds.SORT_POINTS_BY_DISTANCE),
                        "type", new JsonPrimitive("entity"))));
        assertEquals(List.of("health", "cp", "sp"), values(
                ProgramConfigurationOptions.options(
                        catalog.entry(CommonProgramNodeIds.ENTITY_DATA),
                        "data", new JsonPrimitive("health"))));
        assertEquals(List.of("self", "all"), values(
                ProgramConfigurationOptions.options(
                        catalog.entry(CommonProgramNodeIds.DEBUG_OUTPUT),
                        "audience", new JsonPrimitive("self"))));
        assertEquals(19, ProgramConfigurationOptions.options(
                catalog.entry(CommonProgramNodeIds.DEBUG_OUTPUT),
                "value_type", new JsonPrimitive("entity")).size());
    }

    @Test
    void everyKnownFiniteConfigurationUsesOptionsButFreeNumbersRemainText() {
        var mentalout = AbilityProgramDefinitions.mentalout().editorCatalog();
        var scalar = mentalout.entry(CommonProgramNodeIds.SCALAR_CONSTANT);
        assertEquals(4, ProgramConfigurationOptions.options(
                scalar, "type", new JsonPrimitive("integer")).size());
        assertTrue(ProgramConfigurationOptions.options(
                scalar, "value", new JsonPrimitive("12.5")).isEmpty());

        var movement = mentalout.entry(CommonProgramNodeIds.TRIGGER_MOVEMENT);
        assertEquals(
                List.of("jump", "sneak", "sprint", "elytra", "swim"),
                values(ProgramConfigurationOptions.options(
                        movement, "condition", new JsonPrimitive("jump")))
        );
        var loop = mentalout.entry(CommonProgramNodeIds.TRIGGER_LOOP);
        assertEquals(List.of("false", "true"), values(
                ProgramConfigurationOptions.options(
                        loop, "enabled", new JsonPrimitive(true))));
        assertTrue(ProgramConfigurationOptions.isToggle(
                "enabled", new JsonPrimitive(true)));
        assertTrue(ProgramConfigurationOptions.options(
                loop, "interval", new JsonPrimitive(20)).isEmpty());
        assertEquals(List.of("below", "above"), values(
                ProgramConfigurationOptions.options(
                        mentalout.entry(CommonProgramNodeIds.TRIGGER_HEALTH_THRESHOLD),
                        "mode", new JsonPrimitive("below"))));

        assertEquals(
                List.of("entity", "block"),
                values(ProgramConfigurationOptions.options(
                        mentalout.entry(CommonProgramNodeIds.LOOK_TARGET),
                        "target_type",
                        new JsonPrimitive("entity")
                ))
        );
        assertEquals(
                List.of("feet", "center", "eyes"),
                values(ProgramConfigurationOptions.options(
                        mentalout.entry(CommonProgramNodeIds.ENTITY_POSITION),
                        "anchor",
                        new JsonPrimitive("feet")
                ))
        );

        assertEquals(21, ProgramConfigurationOptions.options(
                mentalout.entry(CommonProgramNodeIds.VARIABLE_GET),
                "type",
                new JsonPrimitive("academy:program_type/boolean")
        ).size());
        assertEquals(21, ProgramConfigurationOptions.options(
                mentalout.entry(CommonProgramNodeIds.SELECT_VALUE),
                "type",
                new JsonPrimitive("academy:program_type/boolean")
        ).size());
        assertEquals(9, ProgramConfigurationOptions.options(
                mentalout.entry(CommonProgramNodeIds.FILTER_ENTITY_TYPE),
                "type",
                new JsonPrimitive("living")
        ).size());
        assertEquals(2, ProgramConfigurationOptions.options(
                mentalout.entry(CommonProgramNodeIds.BOOLEAN_CONSTANT),
                "value",
                new JsonPrimitive(false)
        ).size());

        assertEquals(7, precisionOptions(mentalout, PrecisionGraph.NodeKind.ABILITY_SUPPORTED));
        assertEquals(2, precisionOptions(mentalout, PrecisionGraph.NodeKind.SORT_BY_DISTANCE));
        assertEquals(8, precisionOptions(mentalout, PrecisionGraph.NodeKind.TYPE_FILTER));

        var accelerator = AbilityProgramDefinitions.require(
                AcceleratorProgramNodeCatalog.ACCELERATOR).editorCatalog();
        var action = accelerator.entry(AcceleratorProgramNodeIds.DISPLACE_TARGET);
        assertEquals(List.of("0", "1", "2"), values(ProgramConfigurationOptions.options(
                action, "strength", new JsonPrimitive(1))));
        var shockwave = accelerator.entry(AcceleratorProgramNodeIds.KINETIC_SHOCKWAVE);
        assertEquals(2, ProgramConfigurationOptions.options(
                shockwave, "destroy_blocks", new JsonPrimitive(false)).size());
        assertTrue(ProgramConfigurationOptions.options(
                shockwave, "power", new JsonPrimitive(1.0f)).isEmpty());
        assertTrue(ProgramConfigurationOptions.isPowerSlider(
                "power", new JsonPrimitive(1.0f)));
        assertTrue(ProgramConfigurationOptions.options(
                shockwave, "radius", new JsonPrimitive(11)).isEmpty());

        var meltdowner = AbilityProgramDefinitions.require(
                MeltdownerProgramNodeCatalog.MELTDOWNER).editorCatalog();
        assertEquals(List.of("direction", "target"), values(
                ProgramConfigurationOptions.options(
                        meltdowner.entry(MeltdownerProgramNodeIds.ELECTRON_BEAM),
                        "aim_mode", new JsonPrimitive("direction"))));

        var electromaster = AbilityProgramDefinitions.require(
                ElectromasterProgramNodeCatalog.ELECTROMASTER).editorCatalog();
        assertEquals(List.of("entity", "block"), values(
                ProgramConfigurationOptions.options(
                        electromaster.entry(ElectromasterProgramNodeIds.MAGNETIC_MOVE),
                        "target_type", new JsonPrimitive("entity"))));
        assertEquals(List.of("pull", "launch", "transfer"), values(
                ProgramConfigurationOptions.options(
                        electromaster.entry(ElectromasterProgramNodeIds.MAGNETIC_MOVE),
                        "mode", new JsonPrimitive("pull"))));
        assertEquals(List.of("below", "above"), values(
                ProgramConfigurationOptions.options(
                        electromaster.entry(ElectromasterProgramNodeIds.ENERGY_DETECTION),
                        "mode", new JsonPrimitive("below"))));

        var teleport = AbilityProgramDefinitions.require(
                TeleportProgramNodeCatalog.TELEPORT).editorCatalog();
        assertEquals(List.of("entity", "block", "structure"), values(
                ProgramConfigurationOptions.options(
                        teleport.entry(TeleportProgramNodeIds.ENTITY_TELEPORT),
                        "target_type", new JsonPrimitive("entity"))));
        assertEquals(List.of("place", "collect"), values(
                ProgramConfigurationOptions.options(
                        teleport.entry(TeleportProgramNodeIds.BLOCK_ITEM_TELEPORT),
                        "mode", new JsonPrimitive("place"))));

        var aeromanip = AbilityProgramDefinitions.require(
                AeromanipProgramNodeCatalog.AEROMANIP).editorCatalog();
        assertEquals(List.of("instant", "half", "full"), values(
                ProgramConfigurationOptions.options(
                        aeromanip.entry(AeromanipProgramNodeIds.LAMINAR_CUT),
                        "charge_tier", new JsonPrimitive("instant"))));
        assertEquals(List.of("standard", "accelerated", "instant"), values(
                ProgramConfigurationOptions.options(
                        aeromanip.entry(AeromanipProgramNodeIds.LAMINAR_CUT),
                        "charge_acceleration", new JsonPrimitive("standard"))));
        assertEquals(List.of("disabled", "direction", "random"), values(
                ProgramConfigurationOptions.options(
                        aeromanip.entry(AeromanipProgramNodeIds.LAMINAR_CUT),
                        "plane_mode", new JsonPrimitive("disabled"))));
        assertEquals(List.of("entity", "block"), values(
                ProgramConfigurationOptions.options(
                        aeromanip.entry(AeromanipProgramNodeIds.PLACE_TEMPORARY_JET_NOZZLE),
                        "target_type", new JsonPrimitive("entity"))));
        assertTrue(ProgramConfigurationOptions.options(
                aeromanip.entry(AeromanipProgramNodeIds.FIRE_JETS),
                "duration", new JsonPrimitive(8)).isEmpty());
    }

    @Test
    void stepButtonsWrapInBothDirections() {
        var options = ProgramConfigurationOptions.options(
                AbilityProgramDefinitions.mentalout().editorCatalog()
                        .entry(CommonProgramNodeIds.NUMERIC_COMPARE),
                "operator",
                new JsonPrimitive("equal")
        );

        assertEquals("less", ProgramConfigurationOptions.step(
                options, new JsonPrimitive("equal"), 1).value().getAsString());
        assertEquals("greater_equal", ProgramConfigurationOptions.step(
                options, new JsonPrimitive("equal"), -1).value().getAsString());
        assertEquals("equal", ProgramConfigurationOptions.step(
                options, new JsonPrimitive("not_in_catalog"), 1).value().getAsString());
        assertEquals("greater_equal", ProgramConfigurationOptions.step(
                options, new JsonPrimitive("not_in_catalog"), -1).value().getAsString());
    }

    private static List<String> values(List<ProgramConfigurationOptions.Option> options) {
        return options.stream().map(option -> option.value().getAsString()).toList();
    }

    private static int precisionOptions(
            ProgramEditorNodeCatalog catalog,
            PrecisionGraph.NodeKind kind
    ) {
        return ProgramConfigurationOptions.options(
                catalog.entry(PrecisionProgramNodeIds.id(kind)),
                "parameter",
                new JsonPrimitive(kind.defaultParameter())
        ).size();
    }
}
