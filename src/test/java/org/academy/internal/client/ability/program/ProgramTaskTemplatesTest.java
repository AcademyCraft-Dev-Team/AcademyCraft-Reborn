package org.academy.internal.client.ability.program;

import net.minecraft.resources.Identifier;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.AbilityProgram;
import org.academy.api.common.ability.program.ProgramEditorLayout;
import org.academy.api.common.ability.program.ProgramGraph;
import org.academy.api.common.ability.program.ProgramNodeRole;
import org.academy.api.common.ability.program.ProgramValueTypes;
import org.academy.api.common.entitycontrol.ControlCapability;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.mentalout.precision.PrecisionGraph;
import org.academy.internal.common.ability.program.compile.ProgramBookCodec;
import org.academy.internal.common.ability.program.editor.ProgramEditorDocument;
import org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinition;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.internal.common.ability.program.registry.DeclaredProgramDefinitionFixture;
import org.academy.internal.common.ability.program.registry.PrecisionProgramNodeIds;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.academy.internal.common.ability.program.ProgramAssertions.assertEntry;
import static org.academy.internal.common.ability.program.ProgramAssertions.assertNode;
import static org.junit.jupiter.api.Assertions.*;

class ProgramTaskTemplatesTest {
    @Test
    void everyTaskIsAnEditableStandardGraphForItsActualCategory() {
        assertEquals(21, ProgramTaskTemplates.Kind.values().length);
        var categories = new HashSet<Identifier>();
        for (var kind : ProgramTaskTemplates.Kind.values()) {
            var definition = definition(kind);
            var capabilities = ProgramTaskTemplates.requiredCapabilities(definition, kind);
            if (kind != ProgramTaskTemplates.Kind.MENTALOUT_ROSTER_GUARD) assertFalse(capabilities.isEmpty(), kind.name());
            var empty = empty(definition);
            var result = ProgramTaskTemplates.create(empty, definition, capabilities, kind);
            assertEquals(empty.id(), result.id());
            assertEquals(empty.name(), result.name());
            assertEquals(empty.category(), result.category());
            assertEquals(empty.schemaVersion(), result.schemaVersion());
            assertTrue(empty.graph().nodes().isEmpty(), "Creating the example must not mutate the input slot");
            assertTrue(definition.compile(result, capabilities).valid(), kind.name());
            assertEquals(result.graph().nodes().size(), result.editorLayout().nodePositions().size());
            assertEquals(1, result.graph().nodes().stream().filter(node ->
                    assertNode(definition.nodeLookup(), node.type()).role() == ProgramNodeRole.ENTRY).count());
            for (var node : result.graph().nodes()) {
                var metadata = definition.editorCatalog().entry(node.type());
                assertNotNull(metadata, node.type().toString());
                assertTrue(metadata.visible(), node.type().toString());
                assertNotEquals(ProgramEditorNodeCatalog.PresentationStatus.UNRELEASED, metadata.presentationStatus());
                assertNotNull(definition.editorCatalog().schema(node.type(), node.configuration()));
                assertFalse(node.type().getPath().endsWith("/staticize"));
                assertNotEquals(CommonProgramNodeIds.DEBUG_OUTPUT, node.type());
            }
            var moved = new ProgramEditorDocument(result, definition, capabilities)
                    .moveNode(result.graph().nodes().getFirst().id(), 64, 64);
            assertTrue(moved.successful());
            assertTrue(moved.orElseThrow().validation().valid());
            var decoded = ProgramBookCodec.decodeProgram(ProgramBookCodec.encodeProgram(result));
            assertTrue(decoded.valid());
            assertEquals(result, decoded.program(), "Templates require no private persistence format");
            categories.add(kind.category());
        }
        assertEquals(Set.of("accelerator", "electromaster", "aeromanip", "teleport", "meltdowner",
                "darkmatter", "mentalout"), categories.stream().map(Identifier::getPath).collect(Collectors.toSet()));
    }

    @Test
    void taskPaletteRequiresTheOriginalCapabilitiesAndDoesNotCrossCategories() {
        for (var definition : AbilityProgramDefinitions.all()) {
            var kinds = ProgramTaskTemplates.forCategory(definition);
            assertFalse(kinds.isEmpty());
            var allRequired = kinds.stream().flatMap(kind ->
                    ProgramTaskTemplates.requiredCapabilities(definition, kind).stream()).collect(Collectors.toSet());
            var offered = ProgramTaskTemplates.available(definition, allRequired);
            var expected = kinds.stream()
                    .filter(kind -> !kind.advanced() || kind == ProgramTaskTemplates.Kind.DARKMATTER_FILTERED_BLOCK)
                    .filter(kind -> ProgramTaskTemplates.create(
                            empty(definition), definition, allRequired, kind).graph().nodes().stream()
                    .allMatch(node -> assertEntry(definition.editorCatalog(), node.type()).presentationStatus()
                            == ProgramEditorNodeCatalog.PresentationStatus.AVAILABLE)).toList();
            assertEquals(expected, offered);
            assertEquals(offered.stream().filter(kind -> ProgramTaskTemplates.requiredCapabilities(definition, kind).isEmpty()).toList(),
                    ProgramTaskTemplates.available(definition, Set.of()));
            for (var kind : kinds) {
                if (ProgramTaskTemplates.requiredCapabilities(definition, kind).isEmpty()) continue;
                var missing = new HashSet<>(allRequired);
                missing.remove(ProgramTaskTemplates.requiredCapabilities(definition, kind).iterator().next());
                assertFalse(ProgramTaskTemplates.available(definition, missing).contains(kind));
                assertThrows(IllegalArgumentException.class, () -> ProgramTaskTemplates.create(
                        empty(definition), definition, missing, kind));
            }
        }
        var mental = AbilityProgramDefinitions.mentalout();
        assertEquals(Set.of(AcademyCraft.academy(SkillNames.MENTAL_STUPOR)),
                ProgramTaskTemplates.requiredCapabilities(mental, ProgramTaskTemplates.Kind.MENTALOUT_MENTAL_STUPOR));
    }

    @Test
    void advancedTemplatesThatBranchHaveOneSampleAndBothExplicitExitPaths() {
        var advanced = Arrays.stream(ProgramTaskTemplates.Kind.values()).filter(ProgramTaskTemplates.Kind::advanced)
                .filter(kind -> kind != ProgramTaskTemplates.Kind.AEROMANIP_VORTEX_COMPRESSION
                        && kind != ProgramTaskTemplates.Kind.DARKMATTER_CUT_INTERFERENCE
                        && kind != ProgramTaskTemplates.Kind.DARKMATTER_FILTERED_BLOCK).toList();
        assertEquals(6, advanced.size());
        assertEquals(6, advanced.stream().map(ProgramTaskTemplates.Kind::category).distinct().count());
        for (var kind : advanced) {
            var definition = definition(kind);
            var program = ProgramTaskTemplates.create(empty(definition), definition,
                    ProgramTaskTemplates.requiredCapabilities(definition, kind), kind);
            assertEquals(1, program.graph().nodes().stream().filter(node -> node.type().equals(CommonProgramNodeIds.SAMPLE_VALUE)).count());
            var branch = program.graph().nodes().stream().filter(node -> node.type().equals(CommonProgramNodeIds.BRANCH)).findFirst().orElseThrow();
            assertEquals(2, program.graph().nodes().stream().filter(node -> node.type().equals(CommonProgramNodeIds.STOP)).count());
            var falseEdge = program.graph().edges().stream().filter(edge -> edge.from().equals(
                    new ProgramGraph.Endpoint(branch.id(), "false"))).findFirst().orElseThrow();
            assertEquals(CommonProgramNodeIds.STOP, program.graph().nodes().stream().filter(node ->
                    node.id() == falseEdge.to().nodeId()).findFirst().orElseThrow().type());
            assertTrue(program.graph().nodes().size() < 32, kind.name());
        }
    }

    @Test
    void advancedFiltersAndBoundariesKeepTheirActualTypedConfiguration() {
        var guard = advanced(ProgramTaskTemplates.Kind.MENTALOUT_ROSTER_GUARD);
        var support = node(guard, PrecisionProgramNodeIds.id(PrecisionGraph.NodeKind.ABILITY_SUPPORTED));
        assertEquals(ControlCapability.GUARD_CONTROL.ordinal(), support.configuration().getAsJsonObject().get("parameter").getAsInt());
        assertEquals(10.0, node(guard, PrecisionProgramNodeIds.id(PrecisionGraph.NodeKind.GUARD_MODE))
                .configuration().getAsJsonObject().get("parameter").getAsDouble());
        assertTrue(ProgramTaskTemplates.requiredCapabilities(AbilityProgramDefinitions.mentalout(),
                ProgramTaskTemplates.Kind.MENTALOUT_ROSTER_GUARD).isEmpty());
        assertFalse(guard.graph().nodes().stream().anyMatch(node -> node.type().equals(CommonProgramNodeIds.ENTITIES_AROUND)));

        var disassemble = advanced(ProgramTaskTemplates.Kind.DARKMATTER_FILTERED_BLOCK);
        var filter = node(disassemble, org.academy.internal.common.ability.program.ProgramFactorCatalog
                .variant(CommonProgramNodeIds.FILTER_BLOCK_EXACT));
        assertEquals("minecraft:stone", filter.configuration().getAsJsonObject().get("selectors").getAsString());
        var action = node(disassemble, org.academy.internal.common.ability.darkmatter.program.DarkmatterProgramNodeIds.DISASSEMBLE);
        var sample = node(disassemble, AcademyCraft.academy("program/core/state/factor_sample"));
        var branch = node(disassemble, CommonProgramNodeIds.BRANCH);
        assertTrue(disassemble.graph().edges().contains(new ProgramGraph.Edge(
                new ProgramGraph.Endpoint(filter.id(), "blocks"), new ProgramGraph.Endpoint(sample.id(), "value"))));
        assertTrue(disassemble.graph().edges().contains(new ProgramGraph.Edge(
                new ProgramGraph.Endpoint(sample.id(), "value"), new ProgramGraph.Endpoint(action.id(), "targets"))));
        assertTrue(disassemble.graph().edges().contains(new ProgramGraph.Edge(
                new ProgramGraph.Endpoint(branch.id(), "true"), new ProgramGraph.Endpoint(action.id(), "flow"))));
        var mining = advanced(ProgramTaskTemplates.Kind.MELTDOWNER_LOCKED_MINING);
        assertEquals("target", node(mining, AcademyCraft.academy("program/meltdowner/action/mining_beam"))
                .configuration().getAsJsonObject().get("aim_mode").getAsString());
        var charging = advanced(ProgramTaskTemplates.Kind.ELECTROMASTER_RECHARGE_LOW_BATTERY);
        var recharge = node(charging, AcademyCraft.academy("program/core/action/factor_current_recharge"));
        var blocks = node(charging, AcademyCraft.academy("program/core/collection/factor_single"));
        assertEquals("energy", recharge.configuration().getAsJsonObject().get("mode").getAsString());
        assertTrue(charging.graph().edges().contains(new ProgramGraph.Edge(
                new ProgramGraph.Endpoint(blocks.id(), "result"), new ProgramGraph.Endpoint(recharge.id(), "blocks"))));
    }

    private static AbilityProgram advanced(ProgramTaskTemplates.Kind kind) {
        var definition = definition(kind);
        return ProgramTaskTemplates.create(empty(definition), definition, ProgramTaskTemplates.requiredCapabilities(definition, kind), kind);
    }

    private static ProgramGraph.Node node(AbilityProgram program, Identifier type) {
        return program.graph().nodes().stream().filter(node -> node.type().equals(type)).findFirst().orElseThrow();
    }

    @Test
    void populatedMalformedAndForeignSlotsAreNeverOverwritten() {
        var kind = ProgramTaskTemplates.Kind.ACCELERATOR_GUIDE_STRUCTURE;
        var definition = definition(kind);
        var capabilities = ProgramTaskTemplates.requiredCapabilities(definition, kind);
        var example = ProgramTaskTemplates.create(empty(definition), definition, capabilities, kind);
        assertThrows(IllegalArgumentException.class, () -> ProgramTaskTemplates.create(
                example, definition, capabilities, kind));
        var dangling = new AbilityProgram(1, UUID.randomUUID(), "damaged slot", definition.category(),
                new ProgramGraph(List.of(), List.of(new ProgramGraph.Edge(new ProgramGraph.Endpoint(1, "flow"),
                        new ProgramGraph.Endpoint(2, "flow")))), ProgramEditorLayout.EMPTY);
        assertThrows(IllegalArgumentException.class, () -> ProgramTaskTemplates.create(
                dangling, definition, capabilities, kind));
        var foreign = AbilityProgramDefinitions.mentalout();
        assertThrows(IllegalArgumentException.class, () -> ProgramTaskTemplates.create(
                empty(foreign), definition, capabilities, kind));
        assertThrows(IllegalArgumentException.class, () -> ProgramTaskTemplates.create(
                empty(definition), foreign, capabilities, kind));
    }

    @Test
    void basicStructureTasksWireTargetAndVelocityToTheCenterMotionNode() {
        var kinds = Arrays.stream(ProgramTaskTemplates.Kind.values())
                .filter(kind -> kind.name().endsWith("_GUIDE_STRUCTURE")
                        || kind.name().endsWith("_ROTATE_STRUCTURE")).toList();
        assertEquals(6, kinds.size());
        for (var kind : kinds) {
            var definition = definition(kind);
            var program = ProgramTaskTemplates.create(empty(definition), definition,
                    ProgramTaskTemplates.requiredCapabilities(definition, kind), kind);
            var action = program.graph().nodes().stream().filter(node ->
                    assertNode(definition.nodeLookup(), node.type()).role() == ProgramNodeRole.ACTION).findFirst().orElseThrow();
            assertTrue(action.type().getPath().endsWith("/" + kind.category().getPath() + "_center_motion"));
            var inputs = program.graph().edges().stream().filter(edge -> edge.to().nodeId() == action.id())
                    .map(edge -> edge.to().port()).collect(Collectors.toSet());
            assertEquals(kind.name().endsWith("_GUIDE_STRUCTURE")
                    ? Set.of("flow", "structure", "velocity") : Set.of("flow", "structure", "axis", "angular_velocity"), inputs);
            assertEquals(assertEntry(definition.editorCatalog(), action.type()).defaultConfiguration(), action.configuration());
        }
    }

    @Test
    void targetedActionsHaveExplicitTypedTargetsRatherThanImplicitAreaSelection() {
        for (var kind : List.of(ProgramTaskTemplates.Kind.DARKMATTER_DISASSEMBLE_BLOCK,
                ProgramTaskTemplates.Kind.MENTALOUT_MENTAL_STUPOR)) {
            var definition = definition(kind);
            var program = ProgramTaskTemplates.create(empty(definition), definition,
                    ProgramTaskTemplates.requiredCapabilities(definition, kind), kind);
            var target = node(program, AcademyCraft.academy("program/core/query/factor_look_target"));
            assertEquals(kind == ProgramTaskTemplates.Kind.DARKMATTER_DISASSEMBLE_BLOCK ? "block" : "entity",
                    target.configuration().getAsJsonObject().get("kind").getAsString());
            assertFalse(program.graph().nodes().stream().anyMatch(node ->
                    node.type().equals(CommonProgramNodeIds.ENTITIES_AROUND)));
            if (kind == ProgramTaskTemplates.Kind.MENTALOUT_MENTAL_STUPOR) {
                assertTrue(program.graph().nodes().stream().anyMatch(node ->
                        node.type().equals(AcademyCraft.academy("program/core/collection/factor_single"))));
            }
        }
    }

    @Test
    void forwardTeleportUsesTheCastersPositionAndDirectionWithAnEditableDistance() {
        var kind = ProgramTaskTemplates.Kind.TELEPORT_FORWARD;
        var definition = definition(kind);
        var capabilities = ProgramTaskTemplates.requiredCapabilities(definition, kind);
        var program = ProgramTaskTemplates.create(empty(definition), definition, capabilities, kind);
        var distance = program.graph().nodes().stream().filter(node ->
                node.type().equals(CommonProgramNodeIds.FLOAT_CONSTANT)).findFirst().orElseThrow();
        assertEquals(3.0, distance.configuration().getAsJsonObject().get("value").getAsDouble(), 1E-9);
        assertFalse(program.graph().nodes().stream().anyMatch(node ->
                node.type().equals(CommonProgramNodeIds.WORLD_POSITION_CONSTANT)));
        var editedConfiguration = distance.configuration().getAsJsonObject();
        editedConfiguration.addProperty("value", 5.0);
        var edited = new ProgramEditorDocument(program, definition, capabilities)
                .configureNode(distance.id(), editedConfiguration);
        assertTrue(edited.successful());
        assertTrue(edited.orElseThrow().validation().valid());
        var independent = ProgramTaskTemplates.create(empty(definition), definition, capabilities, kind);
        assertEquals(3.0, independent.graph().nodes().stream().filter(node -> node.type().equals(
                CommonProgramNodeIds.FLOAT_CONSTANT)).findFirst().orElseThrow().configuration()
                .getAsJsonObject().get("value").getAsDouble(), 1E-9);
        assertEquals("integer", assertEntry(definition.editorCatalog(), CommonProgramNodeIds.SCALAR_CONSTANT)
                .defaultConfiguration().getAsJsonObject().get("type").getAsString());
    }

    private static AbilityProgramDefinition definition(ProgramTaskTemplates.Kind kind) {
        return kind.advanced() && kind != ProgramTaskTemplates.Kind.DARKMATTER_CUT_INTERFERENCE
                ? DeclaredProgramDefinitionFixture.require(kind.category())
                : AbilityProgramDefinitions.require(kind.category());
    }

    private static AbilityProgram empty(AbilityProgramDefinition definition) {
        return new AbilityProgram(AbilityProgram.CURRENT_SCHEMA_VERSION, UUID.randomUUID(), "editable task",
                definition.category(), ProgramGraph.EMPTY, ProgramEditorLayout.EMPTY);
    }
}
