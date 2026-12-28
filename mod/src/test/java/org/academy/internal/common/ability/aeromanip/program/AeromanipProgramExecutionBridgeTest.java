package org.academy.internal.common.ability.aeromanip.program;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.ResourceLocation;
import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.api.common.ability.program.ProgramGraph;
import org.academy.api.common.ability.program.ProgramStructureAnchor;
import org.academy.api.common.ability.program.ProgramStructureControl;
import org.academy.api.common.ability.program.ProgramStructurePose;
import org.academy.api.common.ability.program.ProgramStructureReference;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.internal.common.ability.program.registry.DeclaredProgramDefinitionFixture;
import org.academy.api.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.api.common.ability.program.ProgramActionTransaction;
import org.academy.api.common.ability.program.ProgramVmResult;
import org.academy.internal.common.ability.aeromanip.charge.AeromanipChargeTier;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.academy.internal.common.ability.program.editor.DeclaredProgramCatalogFixture.assertEntry;
import static org.academy.internal.common.ability.program.editor.DeclaredProgramCatalogFixture.assertNode;
import static org.academy.internal.common.ability.program.editor.DeclaredProgramCatalogFixture.assertSchema;
import static org.academy.internal.common.ability.program.registry.DeclaredProgramDefinitionFixture.assertCompiled;
import static org.junit.jupiter.api.Assertions.*;

class AeromanipProgramExecutionBridgeTest {
    @Test
    void definitionExposesCategoryNodesAndCapabilityBounds() {
        var definition = DeclaredProgramDefinitionFixture.require(
                AeromanipProgramNodeCatalog.AEROMANIP);
        var catalog = definition.editorCatalog();

        for (var id : AeromanipProgramNodeCatalog.INSTANCE.types().keySet()) {
            assertSame(AeromanipProgramNodeCatalog.INSTANCE.find(id),
                    definition.nodeLookup().find(id));
            assertNotNull(definition.executors().find(id), id.toString());
            var entry = catalog.entry(id);
            assertNotNull(entry, id.toString());
            assertTrue(entry.categoryRestricted(), id.toString());
            assertEquals(AeromanipProgramNodeCatalog.AEROMANIP,
                    entry.exclusiveCategory().orElseThrow());
        }
        assertEquals(Set.of(AeromanipProgramCapabilities.AIRFLOW_PUSH),
                assertNode(AeromanipProgramNodeCatalog.INSTANCE, AeromanipProgramNodeIds.AIRFLOW_PUSH)
                        .scope().requiredCapabilities());
        assertEquals(Set.of(AeromanipProgramCapabilities.LAMINAR_CUT),
                assertNode(AeromanipProgramNodeCatalog.INSTANCE, AeromanipProgramNodeIds.LAMINAR_CUT)
                        .scope().requiredCapabilities());
        assertEquals(Set.of(AeromanipProgramCapabilities.HIGH_SPEED_JET),
                assertNode(AeromanipProgramNodeCatalog.INSTANCE, AeromanipProgramNodeIds.PLACE_TEMPORARY_JET_NOZZLE)
                        .scope().requiredCapabilities());
        assertEquals(Set.of(AeromanipProgramCapabilities.HIGH_SPEED_JET),
                assertNode(AeromanipProgramNodeCatalog.INSTANCE, AeromanipProgramNodeIds.FIRE_JETS)
                        .scope().requiredCapabilities());
        assertEquals(Set.of(AeromanipProgramCapabilities.HIGH_SPEED_JET),
                assertNode(AeromanipProgramNodeCatalog.INSTANCE, AeromanipProgramNodeIds.OWNED_JET_NOZZLE_COUNT)
                        .scope().requiredCapabilities());
        assertEquals(Set.of(AeromanipProgramCapabilities.HIGH_SPEED_JET),
                assertNode(AeromanipProgramNodeCatalog.INSTANCE, AeromanipProgramNodeIds.LAUNCH_BLOCK_STRUCTURE)
                        .scope().requiredCapabilities());

        var laminar = (AeromanipProgramNodeCatalog.LaminarCutConfiguration)
                assertNode(AeromanipProgramNodeCatalog.INSTANCE, AeromanipProgramNodeIds.LAMINAR_CUT)
                        .configurationCodec()
                        .parse(JsonOps.INSTANCE,
                                assertEntry(catalog, AeromanipProgramNodeIds.LAMINAR_CUT)
                                        .defaultConfiguration())
                        .result().orElseThrow();
        assertEquals(AeromanipProgramNodeCatalog.ChargeTier.INSTANT,
                laminar.chargeTier());
        assertEquals(AeromanipProgramNodeCatalog.ChargeAcceleration.STANDARD,
                laminar.chargeAcceleration());
        assertEquals(AeromanipProgramNodeCatalog.BladePlaneMode.DISABLED,
                laminar.planeMode());
        assertFalse(assertSchema(catalog, AeromanipProgramNodeIds.LAMINAR_CUT,
                assertEntry(catalog, AeromanipProgramNodeIds.LAMINAR_CUT).defaultConfiguration())
                .input("origin").orElseThrow().required());
        var directedPlane = assertEntry(catalog, AeromanipProgramNodeIds.LAMINAR_CUT)
                .defaultConfiguration().getAsJsonObject().deepCopy();
        directedPlane.addProperty("plane_mode", "direction");
        assertTrue(assertSchema(catalog, AeromanipProgramNodeIds.LAMINAR_CUT, directedPlane)
                .input("plane_direction").orElseThrow().required());
        directedPlane.addProperty("plane_mode", "random");
        assertTrue(assertSchema(catalog, AeromanipProgramNodeIds.LAMINAR_CUT, directedPlane)
                .input("plane_direction").isEmpty());
        var fireJets = (AeromanipProgramNodeCatalog.JetActivationConfiguration)
                assertNode(AeromanipProgramNodeCatalog.INSTANCE, AeromanipProgramNodeIds.FIRE_JETS)
                        .configurationCodec()
                        .parse(JsonOps.INSTANCE,
                                assertEntry(catalog, AeromanipProgramNodeIds.FIRE_JETS)
                                        .defaultConfiguration())
                        .result().orElseThrow();
        assertEquals(8, fireJets.duration());
        var launch = (AeromanipProgramNodeCatalog.BlockStructureLaunchConfiguration)
                assertNode(AeromanipProgramNodeCatalog.INSTANCE, AeromanipProgramNodeIds.LAUNCH_BLOCK_STRUCTURE)
                        .configurationCodec()
                        .parse(JsonOps.INSTANCE,
                                assertEntry(catalog, AeromanipProgramNodeIds.LAUNCH_BLOCK_STRUCTURE)
                                        .defaultConfiguration())
                        .result().orElseThrow();
        assertEquals(1.0f, launch.power());
        assertEquals(2, launch.structureRadius());
        assertEquals(8, launch.duration());
        assertTrue(launch.restoreWhenSettled());
        assertFalse(assertSchema(catalog, AeromanipProgramNodeIds.OWNED_JET_NOZZLE_COUNT,
                        assertEntry(catalog, AeromanipProgramNodeIds.OWNED_JET_NOZZLE_COUNT)
                                .defaultConfiguration())
                .input("direction").orElseThrow().required());

        var blockNozzle = new JsonObject();
        blockNozzle.addProperty("target_type", "block");
        var blockSchema = catalog.schema(
                AeromanipProgramNodeIds.PLACE_TEMPORARY_JET_NOZZLE, blockNozzle);
        assertNotNull(blockSchema);
        assertTrue(blockSchema.input("block").isPresent());
        assertTrue(blockSchema.input("entity").isEmpty());

        var invalid = new JsonObject();
        invalid.addProperty("power", 3);
        assertNull(catalog.schema(AeromanipProgramNodeIds.AIRFLOW_PUSH, invalid));
        var invalidDuration = new JsonObject();
        invalidDuration.addProperty("duration", 61);
        assertNull(catalog.schema(AeromanipProgramNodeIds.FIRE_JETS, invalidDuration));
    }

    @Test
    void airflowPushReceivesSelectedEntityAndTypedDirection() {
        var graph = new ProgramGraph(
                List.of(
                        node(1, AeromanipProgramNodeIds.LOOK_TARGET, new JsonObject()),
                        directionNode(2, 1.0, 0.0, 0.0),
                        node(3, AeromanipProgramNodeIds.AIRFLOW_PUSH, powerConfiguration())
                ),
                List.of(
                        edge(1, "entity", 3, "entity"),
                        edge(2, "direction", 3, "direction")
                )
        );
        var compiled = assertCompiled(DeclaredProgramDefinitionFixture.require(
                        AeromanipProgramNodeCatalog.AEROMANIP)
                .compile(graph, Set.of(AeromanipProgramCapabilities.AIRFLOW_PUSH)));
        assertEquals(3, compiled.entryNodeId());
        var runtime = new FakeRuntime();
        var transaction = new ProgramActionTransaction();

        var result = DeclaredProgramDefinitionFixture.execute(AeromanipProgramNodeCatalog.AEROMANIP,
                compiled, 20L, runtime, transaction);

        assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
        assertEquals(1, transaction.size());
        assertTrue(transaction.commit().successful());
        assertEquals(List.of("push:look_target:1.0,0.0,0.0:1.0"),
                runtime.applied);
        transaction.release();
    }

    @Test
    void openLaminarCutRootStagesAndCommitsTypedDirection() {
        var configuration = new JsonObject();
        configuration.addProperty("power", 2);
        configuration.addProperty("charge_tier", "full");
        configuration.addProperty("charge_acceleration", "instant");
        configuration.addProperty("plane_mode", "direction");
        var graph = new ProgramGraph(
                List.of(
                        directionNode(1, 0.0, 0.0, 1.0),
                        worldPositionNode(3, 2.0, 65.0, 4.0),
                        directionNode(4, 0.0, 1.0, 0.0),
                        node(2, AeromanipProgramNodeIds.LAMINAR_CUT, configuration)
                ),
                List.of(
                        edge(1, "direction", 2, "direction"),
                        edge(3, "position", 2, "origin"),
                        edge(4, "direction", 2, "plane_direction")
                )
        );
        var compiled = assertCompiled(DeclaredProgramDefinitionFixture.require(
                        AeromanipProgramNodeCatalog.AEROMANIP)
                .compile(graph, Set.of(AeromanipProgramCapabilities.LAMINAR_CUT)));
        var runtime = new FakeRuntime();
        var transaction = new ProgramActionTransaction();

        var result = DeclaredProgramDefinitionFixture.execute(AeromanipProgramNodeCatalog.AEROMANIP,
                compiled, 40L, runtime, transaction);

        assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
        assertTrue(transaction.commit().successful());
        assertEquals(List.of(
                "cut:2.0,65.0,4.0:0.0,0.0,1.0:2.0:FULL:2.0:DIRECTION:0.0,1.0,0.0"),
                runtime.applied);
        transaction.release();
    }

    @Test
    void laminarChargeAccelerationTradesCostForDelay() {
        assertEquals(6L, AeromanipProgramExecutionBridge.chargeDelayTicks(
                AeromanipProgramNodeCatalog.ChargeTier.HALF,
                AeromanipProgramNodeCatalog.ChargeAcceleration.STANDARD));
        assertEquals(3L, AeromanipProgramExecutionBridge.chargeDelayTicks(
                AeromanipProgramNodeCatalog.ChargeTier.HALF,
                AeromanipProgramNodeCatalog.ChargeAcceleration.ACCELERATED));
        assertEquals(16L, AeromanipProgramExecutionBridge.chargeDelayTicks(
                AeromanipProgramNodeCatalog.ChargeTier.FULL,
                AeromanipProgramNodeCatalog.ChargeAcceleration.STANDARD));
        assertEquals(8L, AeromanipProgramExecutionBridge.chargeDelayTicks(
                AeromanipProgramNodeCatalog.ChargeTier.FULL,
                AeromanipProgramNodeCatalog.ChargeAcceleration.ACCELERATED));
        assertEquals(0L, AeromanipProgramExecutionBridge.chargeDelayTicks(
                AeromanipProgramNodeCatalog.ChargeTier.FULL,
                AeromanipProgramNodeCatalog.ChargeAcceleration.INSTANT));
        assertEquals(1.0f,
                AeromanipProgramNodeCatalog.ChargeAcceleration.STANDARD.costMultiplier());
        assertEquals(1.5f,
                AeromanipProgramNodeCatalog.ChargeAcceleration.ACCELERATED.costMultiplier());
        assertEquals(2.0f,
                AeromanipProgramNodeCatalog.ChargeAcceleration.INSTANT.costMultiplier());
    }

    @Test
    void temporaryEntityNozzleCanFlowDirectlyIntoConfiguredJetActivation() {
        var nozzleConfiguration = new JsonObject();
        nozzleConfiguration.addProperty("target_type", "entity");
        var activationConfiguration = new JsonObject();
        activationConfiguration.addProperty("duration", 12);
        var graph = new ProgramGraph(
                List.of(
                        node(1, AeromanipProgramNodeIds.LOOK_TARGET, new JsonObject()),
                        directionNode(2, 0.0, 1.0, 0.0),
                        node(3, AeromanipProgramNodeIds.PLACE_TEMPORARY_JET_NOZZLE,
                                nozzleConfiguration),
                        node(4, AeromanipProgramNodeIds.FIRE_JETS,
                                activationConfiguration)
                ),
                List.of(
                        edge(1, "entity", 3, "entity"),
                        edge(2, "direction", 3, "direction"),
                        edge(3, "flow", 4, "flow")
                )
        );
        var compiled = assertCompiled(DeclaredProgramDefinitionFixture.require(
                        AeromanipProgramNodeCatalog.AEROMANIP)
                .compile(graph, Set.of(AeromanipProgramCapabilities.HIGH_SPEED_JET)));
        var runtime = new FakeRuntime();
        var transaction = new ProgramActionTransaction();

        var result = DeclaredProgramDefinitionFixture.execute(AeromanipProgramNodeCatalog.AEROMANIP,
                compiled, 60L, runtime, transaction);

        assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
        assertEquals(2, transaction.size());
        assertTrue(transaction.commit().successful());
        assertEquals(List.of(
                "nozzle:ENTITY:look_target:0.0,1.0,0.0",
                "fire:12"), runtime.applied);
        transaction.release();
    }

    @Test
    void convergingAirflowDerivesPerTargetDirectionsTowardCenter() {
        var configuration = new JsonObject();
        configuration.addProperty("power", 1.0f);
        configuration.addProperty("maximum_targets", 2);
        var graph = new ProgramGraph(
                List.of(
                        worldPositionNode(1, 0.0, 64.0, 2.0),
                        node(2, CommonProgramNodeIds.FLOAT_CONSTANT, floatConfiguration()),
                        node(3, CommonProgramNodeIds.ENTITIES_AROUND, new JsonObject()),
                        node(4, AeromanipProgramNodeIds.CONVERGING_AIRFLOW, configuration)
                ),
                List.of(
                        edge(1, "position", 3, "center"),
                        edge(2, "value", 3, "radius"),
                        edge(3, "entities", 4, "entities"),
                        edge(1, "position", 4, "center")
                )
        );
        var compiled = assertCompiled(DeclaredProgramDefinitionFixture.require(
                        AeromanipProgramNodeCatalog.AEROMANIP)
                .compile(graph, Set.of(AeromanipProgramCapabilities.CONVERGING_AIRFLOW)));
        var runtime = new FakeRuntime();
        var transaction = new ProgramActionTransaction();

        var result = DeclaredProgramDefinitionFixture.execute(AeromanipProgramNodeCatalog.AEROMANIP,
                compiled, 80L, runtime, transaction);

        assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
        assertEquals(2, transaction.size());
        assertTrue(transaction.commit().successful());
        assertEquals(List.of(
                "push:first:0.0,0.0,1.0:1.0",
                "push:second:-0.7071067811865475,0.0,0.7071067811865475:1.0"
        ), runtime.applied);
        transaction.release();
    }

    @Test
    void blockStructureLaunchStagesConfiguredTransactionalAction() {
        var configuration = new JsonObject();
        configuration.addProperty("power", 1.5f);
        configuration.addProperty("radius", 4);
        configuration.addProperty("duration", 6);
        configuration.addProperty("restore_when_settled", false);
        var graph = new ProgramGraph(
                List.of(
                        node(1, CommonProgramNodeIds.BLOCK_POSITION_CONSTANT, blockPositionConfiguration()),
                        directionNode(2, 1.0, 0.0, 0.0),
                        node(3, AeromanipProgramNodeIds.LAUNCH_BLOCK_STRUCTURE, configuration)
                ),
                List.of(
                        edge(1, "position", 3, "block"),
                        edge(2, "direction", 3, "direction")
                )
        );
        var compiled = assertCompiled(DeclaredProgramDefinitionFixture.require(
                        AeromanipProgramNodeCatalog.AEROMANIP)
                .compile(graph, Set.of(AeromanipProgramCapabilities.HIGH_SPEED_JET)));
        var runtime = new FakeRuntime();
        var transaction = new ProgramActionTransaction();

        var result = DeclaredProgramDefinitionFixture.execute(AeromanipProgramNodeCatalog.AEROMANIP,
                compiled, 100L, runtime, transaction);

        assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
        assertEquals(1, transaction.size());
        assertTrue(transaction.commit().successful());
        assertEquals(List.of(
                "launch:2,64,4:1.0,0.0,0.0:1.5:4:6:false"), runtime.applied);
        transaction.release();
    }

    private static ProgramGraph.Node node(
            int id,
            ResourceLocation type,
            JsonObject configuration
    ) {
        var nodeType = DeclaredProgramDefinitionFixture.require(
                AeromanipProgramNodeCatalog.AEROMANIP).nodeLookup().find(type);
        assertNotNull(nodeType, type.toString());
        return new ProgramGraph.Node(id, type, nodeType.schemaVersion(), configuration);
    }

    private static JsonObject powerConfiguration() {
        var configuration = new JsonObject();
        configuration.addProperty("power", 1);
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

    private static JsonObject blockPositionConfiguration() {
        var configuration = new JsonObject();
        configuration.addProperty("dimension", "minecraft:overworld");
        configuration.addProperty("x", 2);
        configuration.addProperty("y", 64);
        configuration.addProperty("z", 4);
        return configuration;
    }

    private static JsonObject floatConfiguration() {
        var configuration = new JsonObject();
        configuration.addProperty("value", 8.0);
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

    private static final class FakeRuntime implements AeromanipProgramRuntime {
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
        public ProgramActionTransaction.ProgramAction airflowPush(
                Object entity,
                ProgramDirection direction,
                float power
        ) {
            return action("push:" + entity + ":" + vector(direction) + ":" + power);
        }

        @Override
        public ProgramActionTransaction.ProgramAction laminarCut(
                @Nullable ProgramWorldPosition origin,
                ProgramDirection direction,
                float power,
                AeromanipChargeTier chargeTier,
                float chargeCostMultiplier,
                @Nullable ProgramDirection planeDirection,
                AeromanipProgramNodeCatalog.BladePlaneMode planeMode
        ) {
            assertNotNull(origin);
            return action("cut:" + origin.x() + "," + origin.y() + "," + origin.z()
                    + ":" + vector(direction) + ":" + power + ":" + chargeTier
                    + ":" + chargeCostMultiplier + ":" + planeMode + ":"
                    + (planeDirection == null ? "none" : vector(planeDirection)));
        }

        @Override
        public ProgramActionTransaction.ProgramAction placeTemporaryJetNozzle(
                Object target,
                ProgramDirection direction,
                AeromanipProgramNodeCatalog.NozzleTargetType targetType
        ) {
            return action("nozzle:" + targetType + ":" + target + ":" + vector(direction));
        }

        @Override
        public ProgramActionTransaction.ProgramAction fireJets(int durationSeconds) {
            return action("fire:" + durationSeconds);
        }

        @Override
        public int ownedJetNozzleCount(
                ProgramWorldPosition center,
                double radius,
                @Nullable ProgramDirection direction
        ) {
            return direction == null ? 4 : 3;
        }

        @Override
        public ProgramActionTransaction.ProgramAction launchBlockStructure(
                ProgramBlockPosition seed,
                ProgramDirection direction,
                AeromanipProgramNodeCatalog.BlockStructureLaunchConfiguration configuration
        ) {
            return action("launch:" + seed.x() + "," + seed.y() + "," + seed.z()
                    + ":" + vector(direction)
                    + ":" + configuration.power()
                    + ":" + configuration.structureRadius()
                    + ":" + configuration.duration()
                    + ":" + configuration.restoreWhenSettled());
        }

        @Override
        public StructureOperation extractStructure(
                ProgramBlockPosition host,
                int radius,
                int budget
        ) {
            throw new UnsupportedOperationException();
        }

        @Override
        public StructureOperation controlStructure(ProgramStructureReference structure) {
            throw new UnsupportedOperationException();
        }

        @Override
        public StructureOperation moveStructure(
                ProgramStructureControl control,
                @Nullable ProgramWorldPosition target,
                @Nullable ProgramStructureAnchor anchor,
                double seconds
        ) {
            throw new UnsupportedOperationException();
        }

        @Override
        public StructureOperation rotateStructure(
                ProgramStructureControl control,
                @Nullable ProgramStructurePose pose
        ) {
            throw new UnsupportedOperationException();
        }

        @Override
        public StructureOperation launchStructure(
                ProgramStructureControl control,
                ProgramDirection direction,
                float power,
                double seconds
        ) {
            throw new UnsupportedOperationException();
        }

        @Override
        public StructureOperation releaseStructure(ProgramStructureControl control) {
            throw new UnsupportedOperationException();
        }

        @Override
        public StructureOperation staticizeStructure(
                ProgramStructureReference structure,
                @Nullable ProgramBlockPosition target
        ) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<ProgramWorldPosition> positionOf(@Nullable Object entityReference) {
            return switch (String.valueOf(entityReference)) {
                case "first" -> Optional.of(new ProgramWorldPosition(
                        ResourceLocation.parse("minecraft:overworld"), 0.0, 64.0, 0.0));
                case "second" -> Optional.of(new ProgramWorldPosition(
                        ResourceLocation.parse("minecraft:overworld"), 2.0, 64.0, 0.0));
                default -> Optional.empty();
            };
        }

        @Override
        public Optional<ProgramDirection> lookDirectionOf(@Nullable Object entityReference) {
            return Optional.empty();
        }

        @Override
        public List<?> entitiesAround(ProgramWorldPosition center, double radius) {
            return List.of("first", "second", "third");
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

        private static String vector(ProgramDirection value) {
            return value.x() + "," + value.y() + "," + value.z();
        }
    }
}
