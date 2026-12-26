package org.academy.internal.common.ability.teleport.program;

import com.google.gson.JsonObject;
import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.api.common.ability.program.ProgramGraph;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.internal.common.ability.program.registry.DeclaredProgramDefinitionFixture;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.internal.common.ability.program.ProgramActionTransaction;
import org.academy.internal.common.ability.program.ProgramVmResult;
import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.academy.internal.common.ability.program.ProgramAssertions.assertNode;
import static org.junit.jupiter.api.Assertions.*;

class TeleportProgramExecutionBridgeTest {
    @Test
    void archivedEntityTeleportWithoutTargetTypeRetainsItsOriginalEntityPort() {
        var oldConfiguration = new JsonObject(); oldConfiguration.addProperty("power", 1);
        var decoded = TeleportProgramNodeCatalog.TargetTeleportConfiguration.CODEC.parse(
                com.mojang.serialization.JsonOps.INSTANCE, oldConfiguration).getOrThrow();
        assertEquals(TeleportProgramNodeCatalog.TargetType.ENTITY, decoded.targetType());
        var schema = DeclaredProgramDefinitionFixture.require(TeleportProgramNodeCatalog.TELEPORT).editorCatalog()
                .schema(TeleportProgramNodeIds.ENTITY_TELEPORT, oldConfiguration);
        assertNotNull(schema);
        assertEquals(org.academy.api.common.ability.program.ProgramValueTypes.ENTITY_REFERENCE,
                schema.input("entity").orElseThrow().type());
        assertTrue(schema.input("structure").isEmpty());
    }

    @Test
    void definitionExposesCategoryNodesAndCapabilityBounds() {
        var definition = DeclaredProgramDefinitionFixture.require(
                TeleportProgramNodeCatalog.TELEPORT);
        var catalog = definition.editorCatalog();

        for (var id : TeleportProgramNodeCatalog.INSTANCE.types().keySet()) {
            assertSame(TeleportProgramNodeCatalog.INSTANCE.find(id),
                    definition.nodeLookup().find(id));
            assertNotNull(definition.executors().find(id), id.toString());
            var entry = catalog.entry(id);
            assertNotNull(entry, id.toString());
            assertTrue(entry.categoryRestricted(), id.toString());
            assertEquals(TeleportProgramNodeCatalog.TELEPORT,
                    entry.exclusiveCategory().orElseThrow());
        }
        assertEquals(Set.of(TeleportProgramCapabilities.SELF_TELEPORT),
                assertNode(TeleportProgramNodeCatalog.INSTANCE, TeleportProgramNodeIds.SELF_TELEPORT)
                        .scope().requiredCapabilities());
        assertEquals(Set.of(TeleportProgramCapabilities.ENTITY_TELEPORT),
                assertNode(TeleportProgramNodeCatalog.INSTANCE, TeleportProgramNodeIds.ENTITY_TELEPORT)
                        .scope().requiredCapabilities());
        assertEquals(Set.of(TeleportProgramCapabilities.SELF_TELEPORT),
                assertNode(TeleportProgramNodeCatalog.INSTANCE, TeleportProgramNodeIds.BLOCK_ITEM_TELEPORT)
                        .scope().requiredCapabilities());

        var blockTeleport = new JsonObject();
        blockTeleport.addProperty("power", 1.0f);
        blockTeleport.addProperty("target_type", "block");
        var blockSchema = catalog.schema(
                TeleportProgramNodeIds.ENTITY_TELEPORT, blockTeleport);
        assertNotNull(blockSchema);
        assertEquals(List.of("flow", "block", "destination", "direction", "power"),
                blockSchema.inputs().stream().map(port -> port.name()).toList());
        assertFalse(blockSchema.input("power").orElseThrow().required());
        var structureTeleport = blockTeleport.deepCopy();
        structureTeleport.addProperty("target_type", "structure");
        var structureSchema = catalog.schema(TeleportProgramNodeIds.ENTITY_TELEPORT, structureTeleport);
        assertNotNull(structureSchema);
        assertEquals(org.academy.api.common.ability.program.ProgramValueTypes.STRUCTURE_REFERENCE,
                structureSchema.input("structure").orElseThrow().type());
        assertEquals(List.of("flow", "structure", "destination", "direction", "power"),
                structureSchema.inputs().stream().map(port -> port.name()).toList());
        var safetySchema = catalog.schema(
                TeleportProgramNodeIds.SPACE_SAFETY, new JsonObject());
        assertNotNull(safetySchema);
        assertEquals(List.of("entity", "position"),
                safetySchema.inputs().stream().map(port -> port.name()).toList());

        var place = new JsonObject();
        place.addProperty("mode", "place");
        var placeSchema = catalog.schema(
                TeleportProgramNodeIds.BLOCK_ITEM_TELEPORT, place);
        assertNotNull(placeSchema);
        assertEquals(List.of("flow", "position", "slot", "direction"),
                placeSchema.inputs().stream().map(port -> port.name()).toList());
        assertFalse(placeSchema.inputs().get(2).required());
        var direction = placeSchema.input("direction").orElseThrow();
        assertFalse(direction.required());
        assertEquals(org.academy.api.common.ability.program.ProgramValueTypes.DIRECTION, direction.type());

        var collect = new JsonObject();
        collect.addProperty("mode", "collect");
        var collectSchema = catalog.schema(
                TeleportProgramNodeIds.BLOCK_ITEM_TELEPORT, collect);
        assertNotNull(collectSchema);
        assertEquals(List.of("flow", "position"),
                collectSchema.inputs().stream().map(port -> port.name()).toList());

        var invalid = new JsonObject();
        invalid.addProperty("power", 3);
        assertNull(catalog.schema(TeleportProgramNodeIds.SELF_TELEPORT, invalid));
    }

    @Test
    void openSelfTeleportRootStagesAndCommitsTypedDestination() {
        var graph = new ProgramGraph(
                List.of(
                        worldPositionNode(1, 4.5, 65.0, -2.5),
                        powerNode(2, TeleportProgramNodeIds.SELF_TELEPORT, 2)
                ),
                List.of(edge(1, "position", 2, "destination"))
        );
        var compiled = DeclaredProgramDefinitionFixture.require(
                        TeleportProgramNodeCatalog.TELEPORT)
                .compile(graph, Set.of(TeleportProgramCapabilities.SELF_TELEPORT));
        assertTrue(compiled.valid(), () -> compiled.diagnostics().toString());
        var compiledProgram = compiled.program();
        assertNotNull(compiledProgram);
        assertEquals(2, compiledProgram.entryNodeId());
        var runtime = new FakeRuntime();
        var transaction = new ProgramActionTransaction();

        var result = DeclaredProgramDefinitionFixture.execute(TeleportProgramNodeCatalog.TELEPORT,
                compiled.program(), 20L, runtime, transaction);

        assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
        assertEquals(1, transaction.size());
        assertTrue(transaction.commit().successful());
        assertEquals(List.of("self:4.5,65.0,-2.5:2.0"), runtime.applied);
        transaction.release();
    }

    @Test
    void entityTeleportReceivesSelectedEntityAndDestination() {
        var graph = new ProgramGraph(
                List.of(
                        node(1, TeleportProgramNodeIds.LOOK_TARGET, new JsonObject()),
                        worldPositionNode(2, 8.0, 70.0, 3.0),
                        powerNode(3, TeleportProgramNodeIds.ENTITY_TELEPORT, 0)
                ),
                List.of(
                        edge(1, "entity", 3, "entity"),
                        edge(2, "position", 3, "destination")
                )
        );
        var compiled = DeclaredProgramDefinitionFixture.require(
                        TeleportProgramNodeCatalog.TELEPORT)
                .compile(graph, Set.of(TeleportProgramCapabilities.ENTITY_TELEPORT));
        assertTrue(compiled.valid(), () -> compiled.diagnostics().toString());
        var runtime = new FakeRuntime();
        var transaction = new ProgramActionTransaction();

        var result = DeclaredProgramDefinitionFixture.execute(TeleportProgramNodeCatalog.TELEPORT,
                compiled.program(), 40L, runtime, transaction);

        assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
        assertTrue(transaction.commit().successful());
        assertEquals(List.of("entity:look_target:8.0,70.0,3.0:0.0"),
                runtime.applied);
        transaction.release();
    }

    @Test
    void blockItemTeleportReceivesPositionSlotAndMode() {
        var trigger = new JsonObject();
        trigger.addProperty("enabled", true);
        trigger.addProperty("interval", 40);
        var blockTeleport = new JsonObject();
        blockTeleport.addProperty("mode", "place");
        blockTeleport.addProperty("impact_damage", true);
        var integer = new JsonObject();
        integer.addProperty("value", 3);
        var graph = new ProgramGraph(
                List.of(
                        node(1, CommonProgramNodeIds.TRIGGER_LOOP, trigger),
                        blockPositionNode(2, 4, 65, -2),
                        node(3, CommonProgramNodeIds.INTEGER_CONSTANT, integer),
                        node(4, TeleportProgramNodeIds.BLOCK_ITEM_TELEPORT, blockTeleport)
                ),
                List.of(
                        edge(1, "flow", 4, "flow"),
                        edge(2, "position", 4, "position"),
                        edge(3, "value", 4, "slot")
                )
        );
        var compiled = DeclaredProgramDefinitionFixture.require(
                        TeleportProgramNodeCatalog.TELEPORT)
                .compile(graph, Set.of(TeleportProgramCapabilities.SELF_TELEPORT));
        assertTrue(compiled.valid(), () -> compiled.diagnostics().toString());
        var runtime = new FakeRuntime();
        var transaction = new ProgramActionTransaction();

        var result = DeclaredProgramDefinitionFixture.execute(TeleportProgramNodeCatalog.TELEPORT,
                compiled.program(), 40L, runtime, transaction);

        assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
        assertTrue(transaction.commit().successful());
        assertEquals(List.of("block_item:4,65,-2:3:PLACE:true"), runtime.applied);
        assertNull(runtime.placementDirection);
        transaction.release();
    }

    @Test
    void directionConstantReachesPlacementWithoutSlotOrDamage() {
        var east = new JsonObject();
        east.addProperty("x", 1);
        east.addProperty("y", 0);
        east.addProperty("z", 0);
        var graph = new ProgramGraph(List.of(
                blockPositionNode(1, 4, 65, -2),
                node(2, CommonProgramNodeIds.DIRECTION_CONSTANT, east),
                node(3, TeleportProgramNodeIds.BLOCK_ITEM_TELEPORT, new JsonObject())
        ), List.of(edge(1, "position", 3, "position"), edge(2, "direction", 3, "direction")));
        var compiled = DeclaredProgramDefinitionFixture.require(TeleportProgramNodeCatalog.TELEPORT)
                .compile(graph, Set.of(TeleportProgramCapabilities.SELF_TELEPORT));
        assertTrue(compiled.valid(), () -> compiled.diagnostics().toString());
        var runtime = new FakeRuntime();
        var transaction = new ProgramActionTransaction();
        var result = DeclaredProgramDefinitionFixture.execute(TeleportProgramNodeCatalog.TELEPORT,
                compiled.program(), 40L, runtime, transaction);
        assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
        assertTrue(transaction.commit().successful());
        assertEquals(List.of("block_item:4,65,-2:0:PLACE:false"), runtime.applied);
        assertEquals(new ProgramDirection(1, 0, 0), runtime.placementDirection);
        transaction.release();
    }

    private static ProgramGraph.Node node(
            int id,
            Identifier type,
            JsonObject configuration
    ) {
        var nodeType = DeclaredProgramDefinitionFixture.require(
                TeleportProgramNodeCatalog.TELEPORT).nodeLookup().find(type);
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

    private static ProgramGraph.Node blockPositionNode(
            int id,
            int x,
            int y,
            int z
    ) {
        var configuration = new JsonObject();
        configuration.addProperty("dimension", "minecraft:overworld");
        configuration.addProperty("x", x);
        configuration.addProperty("y", y);
        configuration.addProperty("z", z);
        return node(id, CommonProgramNodeIds.BLOCK_POSITION_CONSTANT, configuration);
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

    private static final class FakeRuntime implements TeleportProgramRuntime {
        private final List<String> applied = new ArrayList<>();
        private ProgramDirection placementDirection;

        @Override
        public @NonNull Object caster() {
            return "caster";
        }

        @Override
        public @NonNull Optional<Object> lookTarget() {
            return Optional.of("look_target");
        }

        @Override
        public ProgramActionTransaction.ProgramAction teleportSelf(
                ProgramWorldPosition destination,
                float power
        ) {
            return action("self:" + position(destination) + ":" + power);
        }

        @Override
        public ProgramActionTransaction.ProgramAction teleportEntity(
                Object target,
                Object destination,
                ProgramDirection direction,
                float power,
                TeleportProgramNodeCatalog.TargetType targetType
        ) {
            return action("entity:" + target + ":"
                    + position((ProgramWorldPosition) destination) + ":" + power);
        }

        @Override
        public boolean isSpaceSafe(Object entity, ProgramWorldPosition position) {
            return true;
        }

        @Override
        public ProgramActionTransaction.ProgramAction teleportBlockOrItem(
                ProgramBlockPosition position,
                int hotbarSlot,
                TeleportProgramNodeCatalog.BlockItemTeleportMode mode,
                boolean damage,
                float power,
                ProgramDirection direction
        ) {
            placementDirection = direction;
            return action("block_item:" + position.x() + "," + position.y() + ","
                    + position.z() + ":" + hotbarSlot + ":" + mode + ":" + damage);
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

        private static String position(ProgramWorldPosition value) {
            return value.x() + "," + value.y() + "," + value.z();
        }
    }
}
