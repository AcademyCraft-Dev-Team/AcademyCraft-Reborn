package org.academy.internal.common.ability.meltdowner.program;

import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.api.common.ability.program.ProgramGraph;
import org.academy.api.common.ability.program.ProgramInputView;
import org.academy.api.common.ability.program.ProgramPortDefinition;
import org.academy.api.common.ability.program.ProgramValueTypes;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.internal.common.ability.program.registry.DeclaredProgramDefinitionFixture;
import org.academy.api.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.api.common.ability.program.ProgramActionTransaction;
import org.academy.api.common.ability.program.ProgramVmResult;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.academy.internal.common.ability.program.editor.DeclaredProgramCatalogFixture.assertNode;
import static org.academy.internal.common.ability.program.registry.DeclaredProgramDefinitionFixture.assertCompiled;
import static org.junit.jupiter.api.Assertions.*;

class MeltdownerProgramExecutionBridgeTest {
    @Test
    void missingSpatialAddressReturnsFalseWithoutInventingAPosition() {
        var step = MeltdownerProgramExecutionBridge.readAddress(new FakeRuntime(),
                MeltdownerProgramNodeCatalog.AddressSource.BOOKMARK, new ProgramInputView(Map.of()));
        assertEquals(Set.of("available"), step.outputs().keySet());
        assertEquals(ProgramValueTypes.BOOLEAN, step.outputs().get("available").type());
        assertEquals(false, step.outputs().get("available").value());
    }

    @Test
    void definitionExposesCategoryNodesAndCapabilityBounds() {
        var definition = DeclaredProgramDefinitionFixture.require(
                MeltdownerProgramNodeCatalog.MELTDOWNER);
        var catalog = definition.editorCatalog();

        for (var id : MeltdownerProgramNodeCatalog.INSTANCE.types().keySet()) {
            assertSame(MeltdownerProgramNodeCatalog.INSTANCE.find(id),
                    definition.nodeLookup().find(id));
            assertNotNull(definition.executors().find(id), id.toString());
            var entry = catalog.entry(id);
            assertNotNull(entry, id.toString());
            assertTrue(entry.categoryRestricted(), id.toString());
            assertEquals(MeltdownerProgramNodeCatalog.MELTDOWNER,
                    entry.exclusiveCategory().orElseThrow());
        }
        assertEquals(Set.of(MeltdownerProgramCapabilities.ELECTRON_BEAM),
                assertNode(MeltdownerProgramNodeCatalog.INSTANCE, MeltdownerProgramNodeIds.ELECTRON_BEAM)
                        .scope().requiredCapabilities());
        assertEquals(Set.of(MeltdownerProgramCapabilities.MINING_BEAM),
                assertNode(MeltdownerProgramNodeCatalog.INSTANCE, MeltdownerProgramNodeIds.MINING_BEAM)
                        .scope().requiredCapabilities());
        assertEquals(Set.of(MeltdownerProgramCapabilities.ATOMIC_JET),
                assertNode(MeltdownerProgramNodeCatalog.INSTANCE, MeltdownerProgramNodeIds.ATOMIC_JET)
                        .scope().requiredCapabilities());

        var targetAim = new JsonObject();
        targetAim.addProperty("power", 1.0f);
        targetAim.addProperty("aim_mode", "target");
        targetAim.addProperty("destroy_blocks", false);
        var targetSchema = catalog.schema(MeltdownerProgramNodeIds.ELECTRON_BEAM, targetAim);
        assertNotNull(targetSchema);
        assertEquals(List.of("flow", "origin", "target_position", "power"),
                targetSchema.inputs().stream().map(ProgramPortDefinition::name).toList());
        assertFalse(targetSchema.input("power").orElseThrow().required());

        var jet = new JsonObject();
        jet.addProperty("power", 1.0f);
        jet.addProperty("destroy_blocks", true);
        var jetSchema = catalog.schema(MeltdownerProgramNodeIds.ATOMIC_JET, jet);
        assertNotNull(jetSchema);
        assertEquals(List.of("flow", "entity", "direction", "power"),
                jetSchema.inputs().stream().map(ProgramPortDefinition::name).toList());

        var invalid = new JsonObject();
        invalid.addProperty("power", 3);
        assertNull(catalog.schema(MeltdownerProgramNodeIds.ELECTRON_BEAM, invalid));
    }

    @Test
    void dimensionCutStagesOnceWithOptionalPlaneAndRequiresTheLearnedSkill() {
        var definition = DeclaredProgramDefinitionFixture.require(MeltdownerProgramNodeCatalog.MELTDOWNER);
        for (boolean oriented : List.of(false, true)) {
            var nodes = new ArrayList<ProgramGraph.Node>();
            var edges = new ArrayList<ProgramGraph.Edge>();
            nodes.add(directionNode(1, 0, 0, 1));
            nodes.add(node(2, MeltdownerProgramNodeIds.DIMENSION_CUT, new JsonObject()));
            edges.add(edge(1, "direction", 2, "direction"));
            if (oriented) {
                nodes.add(directionNode(3, 1, 0, 0));
                edges.add(edge(3, "direction", 2, "plane_normal"));
            }
            var graph = new ProgramGraph(nodes, edges);
            assertFalse(definition.compile(graph, Set.of()).valid());
            var compiled = assertCompiled(definition.compile(graph, Set.of(MeltdownerProgramCapabilities.ZERO_DIMENSION_POINT)));
            var runtime = new FakeRuntime();
            var transaction = new ProgramActionTransaction();
            var vm = DeclaredProgramDefinitionFixture.execute(MeltdownerProgramNodeCatalog.MELTDOWNER, compiled, 1, runtime, transaction);
            assertEquals(ProgramVmResult.Status.COMPLETED, vm.status());
            assertTrue(runtime.applied.isEmpty());
            assertTrue(transaction.commit().successful());
            assertEquals(List.of("cut:1.0:" + (oriented ? "1.0" : "default")), runtime.applied);
            transaction.release();
        }
    }

    @Test
    void openElectronBeamRootStagesAndCommitsTypedDirection() {
        var beam = new JsonObject();
        beam.addProperty("power", 2);
        beam.addProperty("destroy_projectiles", true);
        var graph = new ProgramGraph(
                List.of(
                        directionNode(1, 0.0, 0.5, 1.0),
                        node(2, MeltdownerProgramNodeIds.ELECTRON_BEAM, beam)
                ),
                List.of(edge(1, "direction", 2, "direction"))
        );
        var compiled = assertCompiled(DeclaredProgramDefinitionFixture.require(
                        MeltdownerProgramNodeCatalog.MELTDOWNER)
                .compile(graph, Set.of(MeltdownerProgramCapabilities.ELECTRON_BEAM)));
        assertEquals(2, compiled.entryNodeId());
        var runtime = new FakeRuntime();
        var transaction = new ProgramActionTransaction();

        var result = DeclaredProgramDefinitionFixture.execute(MeltdownerProgramNodeCatalog.MELTDOWNER,
                compiled, 20L, runtime, transaction);

        assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
        assertEquals(1, transaction.size());
        assertTrue(transaction.commit().successful());
        assertEquals(List.of(
                        "electron:0.0,0.4472135954999579,0.8944271909999159:2.0:true"),
                runtime.applied);
        transaction.release();
    }

    @Test
    void miningBeamReceivesTypedBlockPosition() {
        var graph = new ProgramGraph(
                List.of(
                        node(1, CommonProgramNodeIds.BLOCK_POSITION_CONSTANT, blockPositionConfiguration()),
                        node(2, MeltdownerProgramNodeIds.MINING_BEAM, powerConfiguration())
                ),
                List.of(edge(1, "position", 2, "block"))
        );
        var compiled = assertCompiled(DeclaredProgramDefinitionFixture.require(
                        MeltdownerProgramNodeCatalog.MELTDOWNER)
                .compile(graph, Set.of(MeltdownerProgramCapabilities.MINING_BEAM)));
        var runtime = new FakeRuntime();
        var transaction = new ProgramActionTransaction();

        var result = DeclaredProgramDefinitionFixture.execute(MeltdownerProgramNodeCatalog.MELTDOWNER,
                compiled, 40L, runtime, transaction);

        assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
        assertTrue(transaction.commit().successful());
        assertEquals(List.of("mining:minecraft:overworld:8,70,3:0.0"),
                runtime.applied);
        transaction.release();
    }

    @Test
    void electronFanStagesBoundedBeamPattern() {
        var fan = new JsonObject();
        fan.addProperty("power", 1.0f);
        fan.addProperty("beam_count", 3);
        fan.addProperty("spread_degrees", 0.0f);
        fan.addProperty("destroy_blocks", false);
        var graph = new ProgramGraph(
                List.of(
                        directionNode(1, 0.0, 0.0, 1.0),
                        node(2, MeltdownerProgramNodeIds.ELECTRON_FAN, fan)
                ),
                List.of(edge(1, "direction", 2, "direction"))
        );
        var compiled = assertCompiled(DeclaredProgramDefinitionFixture.require(
                        MeltdownerProgramNodeCatalog.MELTDOWNER)
                .compile(graph, Set.of(MeltdownerProgramCapabilities.ELECTRON_FAN)));
        var runtime = new FakeRuntime();
        var transaction = new ProgramActionTransaction();

        var result = DeclaredProgramDefinitionFixture.execute(MeltdownerProgramNodeCatalog.MELTDOWNER,
                compiled, 60L, runtime, transaction);

        assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
        assertEquals(3, transaction.size());
        assertTrue(transaction.commit().successful());
        assertEquals(List.of(
                "electron:0.0,0.0,1.0:1.0:false",
                "electron:0.0,0.0,1.0:1.0:false",
                "electron:0.0,0.0,1.0:1.0:false"), runtime.applied);
        transaction.release();
    }

    private static ProgramGraph.Node node(
            int id,
            ResourceLocation type,
            JsonObject configuration
    ) {
        var nodeType = DeclaredProgramDefinitionFixture.require(
                MeltdownerProgramNodeCatalog.MELTDOWNER).nodeLookup().find(type);
        assertNotNull(nodeType, type.toString());
        return new ProgramGraph.Node(id, type, nodeType.schemaVersion(), configuration);
    }

    private static JsonObject powerConfiguration() {
        var configuration = new JsonObject();
        configuration.addProperty("power", 0);
        return configuration;
    }

    private static ProgramGraph.Node directionNode(
            int id,
            double x,
            double y,
            double z
    ) {
        var configuration = new JsonObject();
        configuration.addProperty("x", x);
        configuration.addProperty("y", y);
        configuration.addProperty("z", z);
        return node(id, CommonProgramNodeIds.DIRECTION_CONSTANT, configuration);
    }

    private static JsonObject blockPositionConfiguration() {
        var configuration = new JsonObject();
        configuration.addProperty("dimension", "minecraft:overworld");
        configuration.addProperty("x", 8);
        configuration.addProperty("y", 70);
        configuration.addProperty("z", 3);
        return configuration;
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

    private static final class FakeRuntime implements MeltdownerProgramRuntime {
        private final List<String> applied = new ArrayList<>();

        @Override
        public Object caster() {
            return "caster";
        }

        @Override
        public Optional<Object> lookTarget() {
            return Optional.of("look_target");
        }

        @Override
        public ProgramActionTransaction.ProgramAction dimensionCut(ProgramDirection direction, @Nullable ProgramDirection planeNormal) {
            return action("cut:" + direction.z() + ":" + (planeNormal == null ? "default" : planeNormal.x()));
        }

        @Override
        public ProgramActionTransaction.ProgramAction fireElectronBeam(
                @Nullable ProgramWorldPosition origin,
                @Nullable ProgramDirection direction,
                @Nullable ProgramWorldPosition target,
                float power,
                boolean destroyBlocks,
                boolean destroyProjectiles
        ) {
            assertNotNull(direction);
            return action("electron:" + direction.x() + "," + direction.y() + ","
                    + direction.z() + ":" + power + ":" + destroyProjectiles);
        }

        @Override
        public ProgramActionTransaction.ProgramAction fireMiningBeam(
                @Nullable ProgramWorldPosition origin,
                @Nullable ProgramDirection direction,
                @Nullable ProgramWorldPosition target,
                @Nullable ProgramBlockPosition legacyBlock,
                float power
        ) {
            assertNotNull(legacyBlock);
            return action("mining:" + legacyBlock.dimension() + ":" + legacyBlock.x()
                    + "," + legacyBlock.y() + "," + legacyBlock.z() + ":" + power);
        }

        @Override
        public ProgramActionTransaction.ProgramAction atomicJet(
                Object entity,
                ProgramDirection direction,
                float power,
                boolean destroyBlocks
        ) {
            return action("jet:" + entity + ":" + power + ":" + destroyBlocks);
        }

        @Override
        public Optional<ProgramWorldPosition> positionOf(@Nullable Object entityReference) {
            return Optional.empty();
        }

        @Override
        public Optional<ProgramDirection> lookDirectionOf(@Nullable Object entityReference) {
            return Optional.empty();
        }

        @Override
        public List<?> entitiesAround(ProgramWorldPosition center, double radius) {
            return List.of();
        }

        @Override
        public Optional<ProgramBlockPosition> raycastBlock(
                ProgramWorldPosition origin,
                ProgramDirection direction,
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
