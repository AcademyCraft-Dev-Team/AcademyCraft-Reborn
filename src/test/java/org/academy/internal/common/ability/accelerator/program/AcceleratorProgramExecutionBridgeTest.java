package org.academy.internal.common.ability.accelerator.program;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.structure.StructureRef;
import org.academy.internal.common.ability.program.*;
import org.academy.internal.common.ability.program.editor.ProgramEditorDocument;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.DeclaredProgramDefinitionFixture;
import org.academy.internal.common.ability.program.registry.BaseAbilityProgramDefinition;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeIds;
import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.academy.internal.common.ability.program.ProgramAssertions.assertEntry;
import static org.academy.internal.common.ability.program.ProgramAssertions.assertNode;
import static org.junit.jupiter.api.Assertions.*;

class AcceleratorProgramExecutionBridgeTest {
    @Test
    void factorStructureImpulseUsesTheActiveReferenceAndPreservesSignedSpeed() {
        var category = AcceleratorProgramNodeCatalog.ACCELERATOR;
        var definition = AbilityProgramDefinitions.require(category);
        var runtime = new FakeRuntime(List.of());
        var structure = new StructureRef(UUID.randomUUID(), Identifier.withDefaultNamespace("overworld"),
                Identifier.parse("academy:native"), 1L);
        runtime.activeStructure = new ProgramStructureReference(structure, UUID.randomUUID());
        var text = new JsonObject();
        text.addProperty("value", structure.id() + "|" + structure.dimension() + "|" + structure.backend()
                + "|" + structure.generation() + "|" + runtime.activeStructure.runtimeId());
        var kind = new JsonObject();
        kind.addProperty("kind", "structure");
        var direction = new JsonObject();
        direction.addProperty("z", 2);
        var graph = new ProgramGraph(List.of(
                node(0, BaseAbilityProgramDefinition.entryId(category), new JsonObject()),
                node(1, CommonProgramNodeIds.TEXT_CONSTANT, text),
                node(2, Identifier.parse("academy:program/core/query/text_to_factor"), kind),
                node(3, CommonProgramNodeIds.VECTOR_CONSTRUCT, direction),
                floatNode(4, -7.5),
                node(5, CommonProgramNodeIds.FACTOR_VECTOR_PUSH, kind)
        ), List.of(edge(0, "flow", 5, "flow"), edge(1, "value", 2, "text"),
                edge(2, "value", 5, "structure"), edge(3, "vector", 5, "direction"),
                edge(4, "value", 5, "velocity")));
        var compiled = definition.compile(graph, Set.of(Identifier.parse("academy:vector_accel")));
        assertTrue(compiled.valid(), () -> compiled.diagnostics().toString());
        var transaction = new ProgramActionTransaction();
        var result = AcceleratorProgramExecutionBridge.execute(compiled.program(), 0, runtime, transaction);
        assertEquals(ProgramVmResult.Status.COMPLETED, result.status(), result::toString);
        assertTrue(transaction.commit().successful());
        assertEquals(List.of("push_structure:-7.5:0.0,0.0,1.0"), runtime.applied);
        assertTrue(transaction.rollback().successful());
        assertTrue(runtime.applied.isEmpty());
    }

    @Test
    void whiteWingActionsStageInFlowOrderAndRollbackTheirOwnEffects() {
        var category = AcceleratorProgramNodeCatalog.ACCELERATOR;
        var graph = new ProgramGraph(List.of(
                node(0, BaseAbilityProgramDefinition.entryId(category), new JsonObject()),
                node(1, AcceleratorProgramNodeIds.WING_SWEEP, new JsonObject()),
                node(2, AcceleratorProgramNodeIds.WING_DASH, new JsonObject()),
                node(3, AcceleratorProgramNodeIds.GUARD_ENTITY, new JsonObject()),
                node(4, Identifier.parse("academy:program/core/collection/factor_empty"), new JsonObject())
        ), List.of(
                edge(0, "flow", 1, "flow"),
                edge(1, "flow", 2, "flow"),
                edge(2, "flow", 3, "flow"),
                edge(4, "value", 3, "entities")
        ));
        var compiled = DeclaredProgramDefinitionFixture.require(category).compile(
                graph, Set.of(AcceleratorProgramCapabilities.WHITE_WING));
        assertTrue(compiled.valid(), () -> compiled.diagnostics().toString());
        var runtime = new FakeRuntime(List.of());
        var transaction = new ProgramActionTransaction();
        var result = DeclaredProgramDefinitionFixture.execute(AcceleratorProgramNodeCatalog.ACCELERATOR, compiled.program(), 100, runtime, transaction);
        assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
        assertEquals(3, transaction.size());
        assertTrue(runtime.applied.isEmpty());
        assertTrue(transaction.commit().successful());
        assertEquals(List.of("wing_sweep", "wing_dash", "guard:[]"), runtime.applied);
        assertTrue(transaction.rollback().successful());
        assertTrue(runtime.applied.isEmpty());
    }

    @Test
    void editorEnrichesLegacyShockwaveConfigurationWithNewControls() {
        var legacy = new JsonObject();
        legacy.addProperty("strength", 0);
        var program = new AbilityProgram(
                AbilityProgram.CURRENT_SCHEMA_VERSION,
                UUID.randomUUID(),
                "legacy shockwave",
                AcceleratorProgramNodeCatalog.ACCELERATOR,
                new ProgramGraph(List.of(node(
                        0, AcceleratorProgramNodeIds.KINETIC_SHOCKWAVE, legacy)), List.of()),
                ProgramEditorLayout.EMPTY
        );

        var document = new ProgramEditorDocument(
                program,
                DeclaredProgramDefinitionFixture.require(AcceleratorProgramNodeCatalog.ACCELERATOR),
                Set.of(AcceleratorProgramCapabilities.KINETIC_SHOCKWAVE)
        );
        var configuration = document.program().graph().nodes().getFirst()
                .configuration().getAsJsonObject();

        assertEquals(Set.of("power", "destroy_blocks", "radius", "directed"),
                configuration.keySet());
        assertFalse(configuration.get("destroy_blocks").getAsBoolean());
        assertEquals(1.0f, configuration.get("power").getAsFloat());
        assertEquals(8, configuration.get("radius").getAsInt());
    }

    @Test
    void definitionExposesMarkedVectorNodesAndBoundedStrengthDefaults() {
        var definition = DeclaredProgramDefinitionFixture.require(
                AcceleratorProgramNodeCatalog.ACCELERATOR);
        var catalog = definition.editorCatalog();

        for (var id : AcceleratorProgramNodeCatalog.INSTANCE.types().keySet()) {
            assertSame(AcceleratorProgramNodeCatalog.INSTANCE.find(id),
                    definition.nodeLookup().find(id));
            assertNotNull(definition.executors().find(id), id.toString());
            var entry = catalog.entry(id);
            assertNotNull(entry, id.toString());
            assertTrue(entry.categoryRestricted(), id.toString());
            assertEquals(AcceleratorProgramNodeCatalog.ACCELERATOR,
                    entry.exclusiveCategory().orElseThrow());
        }
        assertFalse(assertEntry(catalog, CommonProgramNodeIds.ENTITY_LOOK_DIRECTION)
                .categoryRestricted());
        assertEquals(AcceleratorProgramStrength.STANDARD,
                ((AcceleratorProgramNodeCatalog.DisplacementConfiguration)
                        assertNode(AcceleratorProgramNodeCatalog.INSTANCE, AcceleratorProgramNodeIds.DISPLACE_TARGET)
                                .configurationCodec()
                                .parse(JsonOps.INSTANCE,
                                        assertEntry(catalog, AcceleratorProgramNodeIds.DISPLACE_TARGET)
                                                .defaultConfiguration())
                                .result()
                                .orElseThrow()).tier());
        var shockwave = (AcceleratorProgramNodeCatalog.ShockwaveConfiguration)
                assertNode(AcceleratorProgramNodeCatalog.INSTANCE, AcceleratorProgramNodeIds.KINETIC_SHOCKWAVE)
                        .configurationCodec()
                        .parse(JsonOps.INSTANCE,
                                assertEntry(catalog, AcceleratorProgramNodeIds.KINETIC_SHOCKWAVE)
                                        .defaultConfiguration())
                        .result()
                        .orElseThrow();
        assertEquals(1.0f, shockwave.power());
        assertFalse(shockwave.destroyBlocks());
        assertEquals(8, shockwave.radius());

        var invalid = new JsonObject();
        invalid.addProperty("strength", 3);
        assertNull(catalog.schema(AcceleratorProgramNodeIds.DISPLACE_TARGET, invalid));
        var invalidShockwave = assertEntry(catalog, AcceleratorProgramNodeIds.KINETIC_SHOCKWAVE)
                .defaultConfiguration().getAsJsonObject().deepCopy();
        invalidShockwave.addProperty("power", -0.01f);
        assertNull(catalog.schema(AcceleratorProgramNodeIds.KINETIC_SHOCKWAVE, invalidShockwave));
        invalidShockwave.addProperty("power", 1.0f);
        invalidShockwave.addProperty("radius", 0);
        assertNotNull(catalog.schema(AcceleratorProgramNodeIds.KINETIC_SHOCKWAVE, invalidShockwave));
        invalidShockwave.addProperty("radius", -1);
        assertNull(catalog.schema(AcceleratorProgramNodeIds.KINETIC_SHOCKWAVE, invalidShockwave));
        assertNull(catalog.entry(AcceleratorProgramNodeIds.APPLY_VECTOR));
        assertNull(catalog.entry(AcceleratorProgramNodeIds.KINETIC_IMPACT));
        assertNull(definition.nodeLookup().find(AcceleratorProgramNodeIds.APPLY_VECTOR));
        assertNull(definition.nodeLookup().find(AcceleratorProgramNodeIds.KINETIC_IMPACT));
        assertEquals(Set.of(AcceleratorProgramCapabilities.KINETIC_SHOCKWAVE),
                assertNode(AcceleratorProgramNodeCatalog.INSTANCE, AcceleratorProgramNodeIds.KINETIC_SHOCKWAVE)
                        .scope().requiredCapabilities());
        assertEquals(Set.of(AcceleratorProgramCapabilities.REDIRECT_PROJECTILE),
                assertNode(AcceleratorProgramNodeCatalog.INSTANCE, AcceleratorProgramNodeIds.REDIRECT_PROJECTILE)
                        .scope().requiredCapabilities());
        var movement = assertEntry(catalog, AcceleratorProgramNodeIds.DISPLACE_TARGET).defaultSchema();
        assertEquals(ProgramValueTypes.FACTOR, movement.input("target").orElseThrow().type());
        assertEquals(ProgramValueTypes.VECTOR, movement.input("direction").orElseThrow().type());
        assertEquals(ProgramValueTypes.FLOAT, movement.input("strength").orElseThrow().type());
        assertTrue(movement.input("destination").isEmpty());
    }

    @Test
    void observationInverseAndReflectionDriveMotionRewrite() {
        var rewrite = new JsonObject();
        rewrite.addProperty("power", 1.0f);
        var graph = new ProgramGraph(
                List.of(
                        node(0, BaseAbilityProgramDefinition.entryId(
                                AcceleratorProgramNodeCatalog.ACCELERATOR), new JsonObject()),
                        node(1, AcceleratorProgramNodeIds.CASTER, new JsonObject()),
                        floatNode(2, 1.0),
                        floatNode(3, 2.0),
                        floatNode(4, 3.0),
                        floatNode(5, 4.0),
                        floatNode(6, 2.0),
                        floatNode(7, -1.0),
                        node(8, CommonProgramNodeIds.VECTOR_CONSTRUCT, new JsonObject()),
                        node(9, CommonProgramNodeIds.VECTOR_CONSTRUCT, new JsonObject()),
                        node(10, AcceleratorProgramNodeIds.OBSERVATION_INVERSE, new JsonObject()),
                        directionNode(11, 0.0, 0.0, 1.0),
                        node(12, AcceleratorProgramNodeIds.VECTOR_REFLECTION, new JsonObject()),
                        node(13, AcceleratorProgramNodeIds.REWRITE_MOTION, rewrite)
                ),
                List.of(
                        edge(0, "flow", 13, "flow"),
                        edge(1, "entity", 13, "entity"),
                        edge(2, "value", 8, "x"),
                        edge(3, "value", 8, "y"),
                        edge(4, "value", 8, "z"),
                        edge(5, "value", 9, "x"),
                        edge(6, "value", 9, "y"),
                        edge(7, "value", 9, "z"),
                        edge(8, "vector", 10, "observed"),
                        edge(9, "vector", 10, "expected"),
                        edge(10, "correction", 12, "incident"),
                        edge(11, "direction", 12, "normal"),
                        edge(12, "reflected", 13, "motion")
                )
        );
        var definition = DeclaredProgramDefinitionFixture.require(
                AcceleratorProgramNodeCatalog.ACCELERATOR);
        var compiled = definition.compile(
                graph, Set.of(AcceleratorProgramCapabilities.REWRITE_MOTION));
        assertTrue(compiled.valid(), () -> compiled.diagnostics().toString());
        var runtime = new FakeRuntime(List.of());
        var transaction = new ProgramActionTransaction();

        var result = DeclaredProgramDefinitionFixture.execute(AcceleratorProgramNodeCatalog.ACCELERATOR,
                compiled.program(), 60L, runtime, transaction);

        assertEquals(ProgramVmResult.Status.COMPLETED, result.status(),
                () -> String.valueOf(result.diagnostic()));
        assertEquals(1, transaction.size());
        assertTrue(transaction.commit().successful());
        assertEquals(List.of("rewrite:caster:3.0,0.0,4.0:1.0"), runtime.applied);
        transaction.release();
    }

    @Test
    void incomingProjectileCollectionDrivesAFlowLoop() {
        var foreach = CommonProgramNodeIds.collection("entity", "foreach");
        var graph = new ProgramGraph(
                List.of(
                        node(0, BaseAbilityProgramDefinition.entryId(
                                AcceleratorProgramNodeCatalog.ACCELERATOR), new JsonObject()),
                        node(1, AcceleratorProgramNodeIds.INCOMING_PROJECTILES, new JsonObject()),
                        directionNode(2, 0.0, 0.0, 1.0),
                        node(3, foreach, new JsonObject()),
                        node(4, AcceleratorProgramNodeIds.REDIRECT_PROJECTILE, new JsonObject())
                ),
                List.of(
                        edge(0, "flow", 3, "flow"),
                        edge(1, "entities", 3, "values"),
                        edge(3, "body", 4, "flow"),
                        edge(3, "value", 4, "projectile"),
                        edge(2, "direction", 4, "direction"),
                        edge(4, "flow", 3, "flow")
                )
        );
        var definition = DeclaredProgramDefinitionFixture.require(
                AcceleratorProgramNodeCatalog.ACCELERATOR);
        var compiled = definition.compile(
                graph,
                Set.of(AcceleratorProgramCapabilities.REDIRECT_PROJECTILE)
        );
        assertTrue(compiled.valid(), () -> compiled.diagnostics().toString());
        var runtime = new FakeRuntime(List.of("arrow", "fireball"));
        var transaction = new ProgramActionTransaction();

        var result = DeclaredProgramDefinitionFixture.execute(AcceleratorProgramNodeCatalog.ACCELERATOR,
                compiled.program(), 80L, runtime, transaction);

        assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
        assertEquals(2, transaction.size());
        assertTrue(transaction.commit().successful());
        assertEquals(List.of(
                "redirect:arrow:0.0,0.0,1.0",
                "redirect:fireball:0.0,0.0,1.0"
        ), runtime.applied);
        transaction.release();
    }

    @Test
    void shockwaveAndTargetDisplacementReceiveTypedSpatialTargets() {
        var graph = new ProgramGraph(
                List.of(
                        node(0, BaseAbilityProgramDefinition.entryId(
                                AcceleratorProgramNodeCatalog.ACCELERATOR), new JsonObject()),
                        directionNode(2, 0.0, 1.0, 0.0),
                        worldPositionNode(3, 4.5, 65.0, -2.5),
                        floatNode(4, 0),
                        floatNode(5, 7),
                        shockwaveNode(6, 1.5f, true, 4),
                        node(7, CommonProgramNodeIds.VECTOR_CONSTRUCT, new JsonObject()),
                        strengthNode(8, AcceleratorProgramNodeIds.DISPLACE_TARGET, 0)
                ),
                List.of(
                        edge(0, "flow", 6, "flow"),
                        edge(6, "flow", 8, "flow"),
                        edge(3, "position", 6, "position"),
                        edge(2, "direction", 6, "direction"),
                        edge(4, "value", 7, "x"),
                        edge(5, "value", 7, "y"),
                        edge(4, "value", 7, "z"),
                        edge(7, "vector", 8, "target"),
                        edge(7, "vector", 8, "direction")
                )
        );
        var definition = DeclaredProgramDefinitionFixture.require(
                AcceleratorProgramNodeCatalog.ACCELERATOR);
        var compiled = definition.compile(graph, Set.of(
                AcceleratorProgramCapabilities.APPLY_VECTOR,
                AcceleratorProgramCapabilities.KINETIC_IMPACT
        ));
        assertTrue(compiled.valid(), () -> compiled.diagnostics().toString());
        var runtime = new FakeRuntime(List.of());
        var transaction = new ProgramActionTransaction();

        var result = DeclaredProgramDefinitionFixture.execute(AcceleratorProgramNodeCatalog.ACCELERATOR,
                compiled.program(), 120L, runtime, transaction);

        assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
        assertEquals(2, transaction.size());
        assertTrue(transaction.commit().successful());
        assertEquals(List.of(
                "shockwave:4.5,65.0,-2.5:1.5:true:4:0.0,1.0,0.0",
                "displace_target:Vector[value=ProgramVector[x=0.0, y=7.0, z=0.0]]:0.0,1.0,0.0:CONTROLLED"
        ), runtime.applied);
        transaction.release();
    }

    @Test
    void connectedShockwaveDataAcceptsOpenActionFlowRoot() {
        var graph = new ProgramGraph(
                List.of(
                        node(1, AcceleratorProgramNodeIds.LOOK_TARGET, new JsonObject()),
                        node(2, CommonProgramNodeIds.ENTITY_POSITION, new JsonObject()),
                        node(3, AcceleratorProgramNodeIds.CASTER, new JsonObject()),
                        node(4, CommonProgramNodeIds.ENTITY_LOOK_DIRECTION, new JsonObject()),
                        strengthNode(5, AcceleratorProgramNodeIds.KINETIC_SHOCKWAVE, 1)
                ),
                List.of(
                        edge(1, "entity", 2, "entity"),
                        edge(2, "position", 5, "position"),
                        edge(3, "entity", 4, "entity"),
                        edge(4, "direction", 5, "direction")
                )
        );
        var definition = DeclaredProgramDefinitionFixture.require(
                AcceleratorProgramNodeCatalog.ACCELERATOR);

        var compiled = definition.compile(graph, Set.of(
                AcceleratorProgramCapabilities.KINETIC_SHOCKWAVE));

        assertTrue(compiled.valid(), () -> compiled.diagnostics().toString());
        var compiledProgram = compiled.program();
        assertNotNull(compiledProgram);
        assertEquals(5, compiledProgram.entryNodeId());
    }

    private static ProgramGraph.Node node(
            int id,
            Identifier type,
            JsonObject configuration
    ) {
        var nodeType = DeclaredProgramDefinitionFixture.require(
                AcceleratorProgramNodeCatalog.ACCELERATOR).nodeLookup().find(type);
        assertNotNull(nodeType, type.toString());
        return new ProgramGraph.Node(id, type, nodeType.schemaVersion(), configuration);
    }

    private static ProgramGraph.Node strengthNode(
            int id,
            Identifier type,
            int strength
    ) {
        var configuration = new JsonObject();
        configuration.addProperty("strength", strength);
        return node(id, type, configuration);
    }

    private static ProgramGraph.Node shockwaveNode(
            int id,
            float power,
            boolean destroyBlocks,
            int radius
    ) {
        var configuration = new JsonObject();
        configuration.addProperty("power", power);
        configuration.addProperty("destroy_blocks", destroyBlocks);
        configuration.addProperty("radius", radius);
        return node(id, AcceleratorProgramNodeIds.KINETIC_SHOCKWAVE, configuration);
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

    private static ProgramGraph.Node floatNode(int id, double value) {
        var configuration = new JsonObject();
        configuration.addProperty("value", value);
        return node(id, CommonProgramNodeIds.FLOAT_CONSTANT, configuration);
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

    private static final class FakeRuntime implements AcceleratorProgramRuntime {
        private final List<?> projectiles;
        private final List<String> applied = new ArrayList<>();
        private ProgramStructureReference activeStructure;

        private FakeRuntime(List<?> projectiles) {
            this.projectiles = projectiles;
        }

        @Override
        public @NonNull Object caster() {
            return "caster";
        }

        @Override
        public @NonNull Optional<Object> lookTarget() {
            return Optional.of("look_target");
        }

        @Override
        public List<?> incomingProjectiles() {
            return projectiles;
        }

        @Override
        public boolean isStructureValid(@NonNull ProgramStructureReference structure) {
            return structure.equals(activeStructure);
        }

        @Override
        public ProgramActionTransaction.ProgramAction pushStructure(
                ProgramStructureReference structure, ProgramDirection direction, double speed) {
            assertEquals(activeStructure, structure);
            return action("push_structure:" + speed + ":" + directionKey(direction));
        }

        @Override
        public ProgramActionTransaction.ProgramAction wingSweep() {
            return action("wing_sweep");
        }

        @Override
        public ProgramActionTransaction.ProgramAction wingDash() {
            return action("wing_dash");
        }

        @Override
        public ProgramActionTransaction.ProgramAction guardEntities(ProgramFactor.Collection targets) {
            return action("guard:" + targets.values());
        }

        @Override
        public ProgramActionTransaction.ProgramAction applyVector(
                Object entity,
                ProgramDirection direction,
                AcceleratorProgramStrength strength
        ) {
            return action("vector:" + entity + ":" + strength + ":" + directionKey(direction));
        }

        @Override
        public ProgramActionTransaction.ProgramAction rewriteMotion(
                Object entity,
                ProgramVector motion,
                float power
        ) {
            return action("rewrite:" + entity + ":" + motion.x() + "," + motion.y()
                    + "," + motion.z() + ":" + power);
        }

        @Override
        public ProgramActionTransaction.ProgramAction kineticImpact(
                Object entity,
                ProgramDirection direction,
                AcceleratorProgramStrength strength
        ) {
            return action("impact:" + entity + ":" + strength + ":" + directionKey(direction));
        }

        @Override
        public ProgramActionTransaction.ProgramAction kineticShockwave(
                ProgramWorldPosition position,
                ProgramDirection direction,
                float power,
                boolean destroyBlocks,
                int radius
        ) {
            return action("shockwave:" + positionKey(position) + ":" + power
                    + ":" + destroyBlocks + ":" + radius
                    + ":" + directionKey(direction));
        }

        @Override
        public ProgramActionTransaction.ProgramAction redirectProjectile(
                Object projectile,
                ProgramDirection direction
        ) {
            return action("redirect:" + projectile + ":" + directionKey(direction));
        }

        @Override
        public ProgramActionTransaction.ProgramAction displaceTarget(
                ProgramFactor target,
                ProgramDirection direction,
                AcceleratorProgramStrength strength
        ) {
            return action("displace_target:" + target + ":" + directionKey(direction) + ":" + strength);
        }

        @Override
        public StructureOperation extractStructure(ProgramBlockPosition host, int tier, int budget) {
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
                AcceleratorProgramStrength strength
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

        private static String directionKey(ProgramDirection direction) {
            return direction.x() + "," + direction.y() + "," + direction.z();
        }

        private static String positionKey(ProgramWorldPosition position) {
            return position.x() + "," + position.y() + "," + position.z();
        }

    }
}
