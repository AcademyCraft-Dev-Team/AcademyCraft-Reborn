package org.academy.internal.common.ability.darkmatter.program;

import com.google.gson.JsonObject;
import net.minecraft.resources.Identifier;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramGraph;
import org.academy.api.common.ability.program.ProgramNodeStep;
import org.academy.api.common.ability.program.ProgramValue;
import org.academy.api.common.ability.program.ProgramValueTypes;
import org.academy.api.common.ability.program.ProgramVector;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.internal.common.ability.program.registry.DeclaredProgramDefinitionFixture;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.internal.common.ability.program.ProgramActionTransaction;
import org.academy.internal.common.ability.program.ProgramExecutionFrame;
import org.academy.internal.common.ability.program.ProgramVm;
import org.academy.internal.common.ability.program.ProgramVmResult;
import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.academy.internal.common.ability.program.ProgramAssertions.assertNode;
import static org.junit.jupiter.api.Assertions.*;

class DarkmatterProgramExecutionBridgeTest {
    @Test
    void definitionExposesCategoryNodesAndCapabilityBounds() {
        var definition = DeclaredProgramDefinitionFixture.require(
                DarkmatterProgramNodeCatalog.DARKMATTER);
        var catalog = definition.editorCatalog();

        for (var id : DarkmatterProgramNodeCatalog.INSTANCE.types().keySet()) {
            assertSame(DarkmatterProgramNodeCatalog.INSTANCE.find(id),
                    definition.nodeLookup().find(id));
            assertNotNull(definition.executors().find(id), id.toString());
            var entry = catalog.entry(id);
            assertNotNull(entry, id.toString());
            assertTrue(entry.categoryRestricted(), id.toString());
            assertEquals(DarkmatterProgramNodeCatalog.DARKMATTER,
                    entry.exclusiveCategory().orElseThrow());
        }
        assertEquals(Set.of(DarkmatterProgramCapabilities.DISASSEMBLE),
                assertNode(DarkmatterProgramNodeCatalog.INSTANCE, DarkmatterProgramNodeIds.DISASSEMBLE)
                        .scope().requiredCapabilities());
        assertEquals(Set.of(DarkmatterProgramCapabilities.DARKMATTER_CUT),
                assertNode(DarkmatterProgramNodeCatalog.INSTANCE, DarkmatterProgramNodeIds.DARKMATTER_CUT)
                        .scope().requiredCapabilities());
        assertEquals(Set.of(DarkmatterProgramCapabilities.CREATE_BEETLE),
                assertNode(DarkmatterProgramNodeCatalog.INSTANCE, DarkmatterProgramNodeIds.CREATE_BEETLE)
                        .scope().requiredCapabilities());

        var invalid = new JsonObject();
        invalid.addProperty("power", 3);
        assertNull(catalog.schema(DarkmatterProgramNodeIds.DARKMATTER_CUT, invalid));
    }

    @Test
    void openDarkmatterCutRootStagesAndCommitsTypedDirection() {
        var graph = new ProgramGraph(
                List.of(
                        directionNode(1, 0.0, 0.0, 1.0),
                        powerNode(2, DarkmatterProgramNodeIds.DARKMATTER_CUT, 2)
                ),
                List.of(edge(1, "direction", 2, "direction"))
        );
        var compiled = DeclaredProgramDefinitionFixture.require(
                        DarkmatterProgramNodeCatalog.DARKMATTER)
                .compile(graph, Set.of(DarkmatterProgramCapabilities.DARKMATTER_CUT));
        assertTrue(compiled.valid(), () -> compiled.diagnostics().toString());
        var runtime = new FakeRuntime();
        var transaction = new ProgramActionTransaction();

        var result = DeclaredProgramDefinitionFixture.execute(DarkmatterProgramNodeCatalog.DARKMATTER,
                compiled.program(), 40L, runtime, transaction);

        assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
        assertTrue(transaction.commit().successful());
        assertEquals(List.of("cut:0.0,0.0,1.0:2.0"), runtime.applied);
        transaction.release();
    }

    @Test
    void createBeetleReceivesTypedWorldPosition() {
        var graph = new ProgramGraph(
                List.of(
                        worldPositionNode(1, 4.5, 70.0, -2.5),
                        powerNode(2, DarkmatterProgramNodeIds.CREATE_BEETLE, 2)
                ),
                List.of(edge(1, "position", 2, "position"))
        );
        var compiled = DeclaredProgramDefinitionFixture.require(
                        DarkmatterProgramNodeCatalog.DARKMATTER)
                .compile(graph, Set.of(DarkmatterProgramCapabilities.CREATE_BEETLE));
        assertTrue(compiled.valid(), () -> compiled.diagnostics().toString());
        var runtime = new FakeRuntime();
        var transaction = new ProgramActionTransaction();

        var result = DeclaredProgramDefinitionFixture.execute(DarkmatterProgramNodeCatalog.DARKMATTER,
                compiled.program(), 80L, runtime, transaction);

        assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
        assertTrue(transaction.commit().successful());
        assertEquals(List.of("create:minecraft:overworld:4.5,70.0,-2.5:2.0"),
                runtime.applied);
        transaction.release();
    }

    @Test
    void disassemblyStagesOneMixedFactorCollectionInOrder() {
        var collection = AcademyCraft.academy("program/core/collection/factor_empty");
        var targets = new ProgramFactor.Collection(List.of(
                new ProgramFactor.Entity(new UUID(0, 1)),
                new ProgramFactor.Vector(new ProgramVector(8, 70, 3)),
                new ProgramFactor.Entity(new UUID(0, 2))));
        var graph = new ProgramGraph(
                List.of(
                        node(1, collection, new JsonObject()),
                        powerNode(2, DarkmatterProgramNodeIds.DISASSEMBLE, 2)
                ), List.of(
                        edge(1, "value", 2, "targets")
                )
        );
        var definition = DeclaredProgramDefinitionFixture.require(DarkmatterProgramNodeCatalog.DARKMATTER);
        var compiled = definition.compile(graph, Set.of(DarkmatterProgramCapabilities.DISASSEMBLE));
        assertTrue(compiled.valid(), () -> compiled.diagnostics().toString());
        var runtime = new FakeRuntime();
        var transaction = new ProgramActionTransaction();

        var result = new ProgramVm.Session(Objects.requireNonNull(compiled.program())).run(100L, 64,
                id -> id.equals(collection) ? (_, _, _) -> ProgramNodeStep.data(
                        Map.of("value", new ProgramValue<>(ProgramValueTypes.FACTOR_COLLECTION, targets)))
                        : definition.executors().find(id), new ProgramExecutionFrame(transaction, runtime));

        assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
        assertEquals(1, transaction.size());
        assertTrue(transaction.commit().successful());
        assertEquals(targets.values(), runtime.disassemblyTargets);
        assertEquals(List.of("disassemble:2.0"), runtime.applied);
        transaction.release();
    }

    private static ProgramGraph.Node node(
            int id,
            Identifier type,
            JsonObject configuration
    ) {
        var nodeType = DeclaredProgramDefinitionFixture.require(
                DarkmatterProgramNodeCatalog.DARKMATTER).nodeLookup().find(type);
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

    private static final class FakeRuntime implements DarkmatterProgramRuntime {
        private final List<String> applied = new ArrayList<>();
        private List<ProgramFactor> disassemblyTargets = List.of();

        @Override
        public @NonNull Object caster() {
            return "caster";
        }

        @Override
        public @NonNull Optional<Object> lookTarget() {
            return Optional.of("look_target");
        }

        @Override
        public PhaseState phaseState() {
            return new PhaseState(1.0, 2.0, 3.0, 40.0, 100.0);
        }

        @Override
        public ProgramActionTransaction.ProgramAction disassemble(ProgramFactor.Collection targets, float power) {
            return () -> {
                disassemblyTargets = targets.values();
                return action("disassemble:" + power).apply();
            };
        }

        @Override
        public ProgramActionTransaction.ProgramAction darkmatterCut(
                ProgramDirection direction,
                float power
        ) {
            return action("cut:" + direction.x() + "," + direction.y() + ","
                    + direction.z() + ":" + power);
        }

        @Override
        public ProgramActionTransaction.ProgramAction createBeetle(
                ProgramWorldPosition position,
                float power
        ) {
            return action("create:" + position.dimension() + ":" + position.x() + ","
                    + position.y() + "," + position.z() + ":" + power);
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
            return List.of("first", "second", "third");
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
