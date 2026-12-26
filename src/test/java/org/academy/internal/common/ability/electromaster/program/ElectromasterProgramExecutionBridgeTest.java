package org.academy.internal.common.ability.electromaster.program;

import com.google.gson.JsonObject;
import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.api.common.ability.program.ProgramGraph;
import org.academy.api.common.ability.program.ProgramStructureAnchor;
import org.academy.api.common.ability.program.ProgramStructureControl;
import org.academy.api.common.ability.program.ProgramStructurePose;
import org.academy.api.common.ability.program.ProgramStructureReference;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.internal.common.ability.program.registry.DeclaredProgramDefinitionFixture;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.internal.common.ability.program.ProgramActionTransaction;
import org.academy.internal.common.ability.program.ProgramVmResult;
import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.academy.internal.common.ability.program.ProgramAssertions.assertNode;
import static org.junit.jupiter.api.Assertions.*;

class ElectromasterProgramExecutionBridgeTest {
    @Test
    void definitionExposesCategoryNodesAndCapabilityBounds() {
        var definition = DeclaredProgramDefinitionFixture.require(
                ElectromasterProgramNodeCatalog.ELECTROMASTER);
        var catalog = definition.editorCatalog();

        for (var id : ElectromasterProgramNodeCatalog.INSTANCE.types().keySet()) {
            assertSame(ElectromasterProgramNodeCatalog.INSTANCE.find(id),
                    definition.nodeLookup().find(id));
            assertNotNull(definition.executors().find(id), id.toString());
            var entry = catalog.entry(id);
            assertNotNull(entry, id.toString());
            assertTrue(entry.categoryRestricted(), id.toString());
            assertEquals(ElectromasterProgramNodeCatalog.ELECTROMASTER,
                    entry.exclusiveCategory().orElseThrow());
        }
        assertEquals(Set.of(ElectromasterProgramCapabilities.ARC_DISCHARGE),
                assertNode(ElectromasterProgramNodeCatalog.INSTANCE, ElectromasterProgramNodeIds.ARC_DISCHARGE)
                        .scope().requiredCapabilities());
        assertEquals(Set.of(ElectromasterProgramCapabilities.MAGNETIC_MOVE),
                assertNode(ElectromasterProgramNodeCatalog.INSTANCE, ElectromasterProgramNodeIds.MAGNETIC_MOVE)
                        .scope().requiredCapabilities());
        assertEquals(Set.of(ElectromasterProgramCapabilities.CURRENT_RECHARGE),
                assertNode(ElectromasterProgramNodeCatalog.INSTANCE, ElectromasterProgramNodeIds.CURRENT_RECHARGE)
                        .scope().requiredCapabilities());

        var magneticBlock = new JsonObject();
        magneticBlock.addProperty("power", 1.0f);
        magneticBlock.addProperty("target_type", "block");
        magneticBlock.addProperty("mode", "launch");
        var magneticSchema = catalog.schema(
                ElectromasterProgramNodeIds.MAGNETIC_MOVE, magneticBlock);
        assertNotNull(magneticSchema);
        assertEquals(List.of("flow", "block", "destination", "power"),
                magneticSchema.inputs().stream().map(port -> port.name()).toList());
        assertFalse(magneticSchema.input("power").orElseThrow().required());

        var energyBlock = new JsonObject();
        energyBlock.addProperty("target_type", "block");
        energyBlock.addProperty("mode", "below");
        energyBlock.addProperty("percent", 50.0f);
        var energySchema = catalog.schema(
                ElectromasterProgramNodeIds.ENERGY_DETECTION, energyBlock);
        assertNotNull(energySchema);
        assertEquals(List.of("block", "percent"),
                energySchema.inputs().stream().map(port -> port.name()).toList());
        assertFalse(energySchema.input("percent").orElseThrow().required());

        var invalid = new JsonObject();
        invalid.addProperty("power", 3);
        assertNull(catalog.schema(ElectromasterProgramNodeIds.ARC_DISCHARGE, invalid));
    }

    @Test
    void openArcRootStagesAndCommitsElectricalAction() {
        var graph = new ProgramGraph(
                List.of(
                        node(1, ElectromasterProgramNodeIds.LOOK_TARGET, new JsonObject()),
                        powerNode(2, ElectromasterProgramNodeIds.ARC_DISCHARGE, 2)
                ),
                List.of(edge(1, "entity", 2, "entity"))
        );
        var compiled = DeclaredProgramDefinitionFixture.require(
                        ElectromasterProgramNodeCatalog.ELECTROMASTER)
                .compile(graph, Set.of(ElectromasterProgramCapabilities.ARC_DISCHARGE));
        assertTrue(compiled.valid(), () -> compiled.diagnostics().toString());
        var compiledProgram = compiled.program();
        assertNotNull(compiledProgram);
        assertEquals(2, compiledProgram.entryNodeId());
        var runtime = new FakeRuntime();
        var transaction = new ProgramActionTransaction();

        var result = DeclaredProgramDefinitionFixture.execute(ElectromasterProgramNodeCatalog.ELECTROMASTER,
                compiled.program(), 20L, runtime, transaction);

        assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
        assertEquals(1, transaction.size());
        assertTrue(transaction.commit().successful());
        assertEquals(List.of("arc:look_target:2.0"), runtime.applied);
        transaction.release();
    }

    @Test
    void magneticMoveReceivesTypedDestination() {
        var magnetic = new JsonObject();
        magnetic.addProperty("power", 0);
        magnetic.addProperty("force_magnetize", true);
        var graph = new ProgramGraph(
                List.of(
                        node(1, ElectromasterProgramNodeIds.CASTER, new JsonObject()),
                        worldPositionNode(2, 4.5, 65.0, -2.5),
                        node(3, ElectromasterProgramNodeIds.MAGNETIC_MOVE, magnetic)
                ),
                List.of(
                        edge(1, "entity", 3, "entity"),
                        edge(2, "position", 3, "destination")
                )
        );
        var compiled = DeclaredProgramDefinitionFixture.require(
                        ElectromasterProgramNodeCatalog.ELECTROMASTER)
                .compile(graph, Set.of(ElectromasterProgramCapabilities.MAGNETIC_MOVE));
        assertTrue(compiled.valid(), () -> compiled.diagnostics().toString());
        var runtime = new FakeRuntime();
        var transaction = new ProgramActionTransaction();

        var result = DeclaredProgramDefinitionFixture.execute(ElectromasterProgramNodeCatalog.ELECTROMASTER,
                compiled.program(), 40L, runtime, transaction);

        assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
        assertTrue(transaction.commit().successful());
        assertEquals(List.of("magnetic:caster:4.5,65.0,-2.5:0.0:true"),
                runtime.applied);
        transaction.release();
    }

    @Test
    void magneticScanDrivesAttenuatingChainDischarge() {
        var chain = new JsonObject();
        chain.addProperty("power", 2.0f);
        chain.addProperty("maximum_jumps", 2);
        var graph = new ProgramGraph(
                List.of(
                        worldPositionNode(1, 0.0, 64.0, 0.0),
                        floatNode(2, 12.0),
                        node(3, ElectromasterProgramNodeIds.MAGNETIC_ENTITIES,
                                new JsonObject()),
                        node(4, ElectromasterProgramNodeIds.CHAIN_DISCHARGE, chain)
                ),
                List.of(
                        edge(1, "position", 3, "center"),
                        edge(2, "value", 3, "radius"),
                        edge(3, "entities", 4, "entities")
                )
        );
        var compiled = DeclaredProgramDefinitionFixture.require(
                        ElectromasterProgramNodeCatalog.ELECTROMASTER)
                .compile(graph, Set.of(ElectromasterProgramCapabilities.CHAIN_DISCHARGE));
        assertTrue(compiled.valid(), () -> compiled.diagnostics().toString());
        var runtime = new FakeRuntime();
        var transaction = new ProgramActionTransaction();

        var result = DeclaredProgramDefinitionFixture.execute(ElectromasterProgramNodeCatalog.ELECTROMASTER,
                compiled.program(), 80L, runtime, transaction);

        assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
        assertEquals(2, transaction.size());
        assertTrue(transaction.commit().successful());
        assertEquals(List.of("chain:caster->iron_item:2.0", "chain:iron_item->armored_target:1.7"),
                runtime.applied);
        transaction.release();
    }

    private static ProgramGraph.Node node(
            int id,
            Identifier type,
            JsonObject configuration
    ) {
        var nodeType = DeclaredProgramDefinitionFixture.require(
                ElectromasterProgramNodeCatalog.ELECTROMASTER).nodeLookup().find(type);
        assertNotNull(nodeType, type.toString());
        return new ProgramGraph.Node(id, type, nodeType.schemaVersion(), configuration);
    }

    private static ProgramGraph.Node powerNode(
            int id,
            Identifier type,
            int power
    ) {
        var configuration = new JsonObject();
        configuration.addProperty("power", power);
        return node(id, type, configuration);
    }

    private static ProgramGraph.Node worldPositionNode(
            int id,
            double x,
            double y,
            double z
    ) {
        var configuration = new JsonObject();
        configuration.addProperty("dimension", "minecraft:overworld");
        configuration.addProperty("x", x);
        configuration.addProperty("y", y);
        configuration.addProperty("z", z);
        return node(id, CommonProgramNodeIds.WORLD_POSITION_CONSTANT, configuration);
    }

    private static ProgramGraph.Node floatNode(int id, double value) {
        var configuration = new JsonObject();
        configuration.addProperty("value", value);
        return node(id, CommonProgramNodeIds.FLOAT_CONSTANT, configuration);
    }

    private static ProgramGraph.Edge edge(
            int fromNode,
            String fromPort,
            int toNode,
            String toPort
    ) {
        return new ProgramGraph.Edge(
                new ProgramGraph.Endpoint(fromNode, fromPort),
                new ProgramGraph.Endpoint(toNode, toPort)
        );
    }

    private static final class FakeRuntime implements ElectromasterProgramRuntime {
        private final List<String> applied = new ArrayList<>();

        @Override
        public @NonNull Object caster() {
            return "caster";
        }

        @Override
        public @NonNull Optional<Object> lookTarget() {
            return Optional.of("look_target");
        }

        @Override
        public ProgramActionTransaction.ProgramAction arcDischarge(
                Object entity,
                float power
        ) {
            return action("arc:" + entity + ":" + power);
        }

        @Override
        public ProgramActionTransaction.ProgramAction arcDischargeFrom(Object origin, Object entity, float power) {
            return action("chain:" + origin + "->" + entity + ":" + power);
        }

        @Override
        public ProgramActionTransaction.ProgramAction magneticMove(
                Object target,
                ProgramWorldPosition destination,
                float power,
                ElectromasterProgramNodeCatalog.EnergyTargetType targetType,
                ElectromasterProgramNodeCatalog.MagneticMode mode,
                boolean forceMagnetize
        ) {
            return action("magnetic:" + target + ":" + destination.x() + ","
                    + destination.y() + "," + destination.z() + ":" + power
                    + ":" + forceMagnetize);
        }

        @Override
        public List<ProgramBlockPosition> chargeableBlocksAround(
                ProgramWorldPosition center,
                double radius
        ) {
            return List.of();
        }

        @Override
        public List<?> magneticEntitiesAround(ProgramWorldPosition center, double radius) {
            return List.of("iron_item", "armored_target");
        }

        @Override
        public OptionalDouble entityEnergyFraction(Object entity) {
            return OptionalDouble.of(0.5);
        }

        @Override
        public OptionalDouble blockEnergyFraction(ProgramBlockPosition block) {
            return OptionalDouble.of(0.5);
        }

        @Override
        public int redstonePower(ProgramBlockPosition block) {
            return 0;
        }

        @Override
        public ProgramActionTransaction.ProgramAction currentRecharge(
                Object target,
                ElectromasterProgramNodeCatalog.EnergyTargetType targetType
        ) {
            return action("recharge:" + target + ":" + targetType);
        }

        @Override
        public StructureOperation extractStructure(
                ProgramBlockPosition host,
                int budget,
                boolean forceMagnetize
        ) {
            return StructureOperation.unavailable("not_used_by_this_fixture");
        }

        @Override
        public StructureOperation controlStructure(ProgramStructureReference structure) {
            return StructureOperation.unavailable("not_used_by_this_fixture");
        }

        @Override
        public StructureOperation moveStructure(
                ProgramStructureControl control,
                ProgramWorldPosition target,
                ProgramStructureAnchor anchor,
                double seconds
        ) {
            return StructureOperation.unavailable("not_used_by_this_fixture");
        }

        @Override
        public StructureOperation rotateStructure(
                ProgramStructureControl control,
                ProgramStructurePose pose
        ) {
            return StructureOperation.unavailable("not_used_by_this_fixture");
        }

        @Override
        public StructureOperation launchStructure(
                ProgramStructureControl control,
                ProgramDirection direction,
                float power
        ) {
            return StructureOperation.unavailable("not_used_by_this_fixture");
        }

        @Override
        public StructureOperation releaseStructure(ProgramStructureControl control) {
            return StructureOperation.unavailable("not_used_by_this_fixture");
        }

        @Override
        public StructureOperation staticizeStructure(
                ProgramStructureReference structure,
                ProgramBlockPosition target
        ) {
            return StructureOperation.unavailable("not_used_by_this_fixture");
        }

        @Override
        public @NonNull Optional<ProgramWorldPosition> positionOf(@NonNull Object entityReference) {
            return Optional.empty();
        }

        @Override
        public @NonNull Optional<ProgramDirection> lookDirectionOf(@NonNull Object entityReference) {
            return Optional.empty();
        }

        @Override
        public @NonNull List<?> entitiesAround(@NonNull ProgramWorldPosition center, double radius) {
            return List.of();
        }

        @Override
        public @NonNull Optional<ProgramBlockPosition> raycastBlock(
                @NonNull ProgramWorldPosition origin,
                @NonNull ProgramDirection direction,
                double maximumDistance
        ) {
            return Optional.empty();
        }

        private ProgramActionTransaction.ProgramAction action(String description) {
            return () -> {
                applied.add(description);
                return () -> applied.remove(description);
            };
        }
    }
}
