package org.academy.internal.common.ability.program;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.ability.program.compile.ProgramBookCodec;
import org.academy.api.common.structure.StructureRef;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.BaseAbilityProgramDefinition;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeCatalog;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.academy.internal.common.ability.program.editor.DeclaredProgramCatalogFixture.*;
import static org.academy.internal.common.ability.program.registry.DeclaredProgramDefinitionFixture.assertCompiled;
import static org.junit.jupiter.api.Assertions.*;

class ProgramStructureGroupNodesTest {
    private static final List<String> CATEGORIES = List.of("accelerator", "electromaster", "aeromanip");
    private static final ProgramStructureReference TARGET = new ProgramStructureReference(new StructureRef(UUID.randomUUID(),
            Identifier.parse("minecraft:overworld"), Identifier.parse("academy:test"), 1), UUID.randomUUID());

    private static ProgramInputView inputs(List<ProgramStructureReference> targets) {
        return new ProgramInputView(Map.of("structures", List.of(new ProgramValue<>(ProgramValueTypes.STRUCTURE_SET, targets)),
                "displacement", List.of(new ProgramValue<>(ProgramValueTypes.VECTOR, new ProgramVector(1, 2, 3))),
                "axis", List.of(new ProgramValue<>(ProgramValueTypes.DIRECTION, new ProgramDirection(0, 1, 0))),
                "pose", List.of(new ProgramValue<>(ProgramValueTypes.STRUCTURE_POSE, new ProgramStructurePose(new ProgramDirection(0, 1, 0), 0.5)))));
    }

    private static Identifier action(String category, String action) {
        return Identifier.parse("academy:program/" + category + "/action/structure/" + action);
    }

    private static ProgramGraph.Edge edge(int from, String output, int to, String input) {
        return new ProgramGraph.Edge(new ProgramGraph.Endpoint(from, output), new ProgramGraph.Endpoint(to, input));
    }

    @Test
    void eachRegisteredActionSnapshotsOnceAndPollsWithoutReacquiringOrRetargeting() {
        for (var category : CATEGORIES)
            for (var action : List.of("rotate_group", "reset_group", "spin_group", "move_group")) {
                var runtime = new Runtime();
                var definition = AbilityProgramDefinitions.require(Identifier.parse("academy:" + category));
                var id = action(category, action);
                var type = assertNode(definition.nodeLookup(), id);
                var entry = assertEntry(definition.editorCatalog(), id);
                var config = type.configurationCodec().parse(JsonOps.INSTANCE, entry.defaultConfiguration()).getOrThrow();
                @SuppressWarnings("unchecked") var executor = (ProgramNodeExecutor<Object>) definition.executors().find(id);
                assertNotNull(executor, id.toString());
                var state = new HashMap<String, Object>();
                var context = new ProgramVmContext(0, new HashMap<>(), state, new ProgramExecutionFrame(new ProgramActionTransaction(), runtime));
                context.enterNode(7, id);
                assertEquals(ProgramNodeStep.Directive.RETRY, executor.execute(context, config, inputs(List.of(TARGET, TARGET))).directive());
                assertEquals(List.of(TARGET), runtime.targets);
                assertEquals(ProgramNodeStep.Directive.RETRY, executor.execute(context, config, inputs(List.of())).directive());
                var completed = executor.execute(context, config, inputs(List.of()));
                assertEquals(ProgramNodeStep.Directive.CONTINUE, completed.directive());
                assertEquals(List.of(TARGET), completed.outputs().get("structures").value());
                assertEquals(1, runtime.starts);
                assertEquals(2, runtime.polls);
                assertTrue(state.isEmpty());
                assertTrue(entry.visible());
                assertEquals(ProgramValueTypes.STRUCTURE_SET, assertSchema(definition.editorCatalog(), id,
                        entry.defaultConfiguration()).input("structures").orElseThrow().type());
            }
    }

    @Test
    void basicActionsNeedOnlyTheTriggerAndOneActionAndSingleSelectionsConnectDirectly() {
        for (var category : CATEGORIES)
            for (var action : List.of("move_group", "rotate_group", "reset_group", "spin_group")) {
                var definition = AbilityProgramDefinitions.require(Identifier.parse("academy:" + category));
                var id = action(category, action);
                var graph = new ProgramGraph(List.of(
                        new ProgramGraph.Node(0, BaseAbilityProgramDefinition.entryId(definition.category()), 1, new JsonObject()),
                        new ProgramGraph.Node(1, id, 1, assertEntry(definition.editorCatalog(), id).defaultConfiguration())),
                        List.of(edge(0, "flow", 1, "flow")));
                var skill = Identifier.parse("academy:" + switch (category) {
                    case "accelerator" -> "kinetic_throw";
                    case "electromaster" -> "magnet_manipulation";
                    default -> "high_speed_jet";
                });
                var compiled = assertCompiled(definition.compile(graph, Set.of(skill)));
                var runtime = new Runtime();
                var session = new ProgramVm.Session(compiled);
                var frame = new ProgramExecutionFrame(new ProgramActionTransaction(), runtime);
                assertEquals(ProgramVmResult.Status.SUSPENDED, session.run(0, 1000, definition.executors(), frame).status());
                session.run(1, 1000, definition.executors(), frame);
                assertEquals(ProgramVmResult.Status.COMPLETED, session.run(2, 1000, definition.executors(), frame).status());
                assertEquals(List.of(TARGET), runtime.targets);
                assertEquals(1, runtime.starts);
            }
        var runtime = new Runtime();
        var context = new ProgramVmContext(0, new HashMap<>(), new HashMap<>(), new ProgramExecutionFrame(new ProgramActionTransaction(), runtime));
        context.enterNode(7, action("accelerator", "move_group"));
        var single = new ProgramInputView(Map.of("structure", List.of(new ProgramValue<>(ProgramValueTypes.STRUCTURE_REFERENCE, TARGET))));
        assertEquals(ProgramNodeStep.Directive.RETRY, ProgramStructureGroupExecutors.move(context, new ProgramStructureMovementNodes.Configuration(1), single).directive());
        assertEquals(List.of(TARGET), runtime.targets);
        var ambiguous = new ProgramInputView(Map.of("structure", List.of(new ProgramValue<>(ProgramValueTypes.STRUCTURE_REFERENCE, TARGET)),
                "structures", List.of(new ProgramValue<>(ProgramValueTypes.STRUCTURE_SET, List.of(TARGET)))));
        context.enterNode(8, action("accelerator", "move_group"));
        assertThrows(ProgramActionFailure.class, () -> ProgramStructureGroupExecutors.move(context, new ProgramStructureMovementNodes.Configuration(1), ambiguous));
        assertEquals(1, runtime.starts);
    }

    @Test
    void optionalDurationIsCapturedOnceAndDoesNotChangeDuringPolling() {
        var runtime = new Runtime();
        var state = new HashMap<String, Object>();
        var context = new ProgramVmContext(0, new HashMap<>(), state,
                new ProgramExecutionFrame(new ProgramActionTransaction(), runtime));
        context.enterNode(7, action("accelerator", "move_group"));
        var values = new HashMap<String, List<ProgramValue<?>>>();
        values.put("structures", List.of(new ProgramValue<>(ProgramValueTypes.STRUCTURE_SET, List.of(TARGET))));
        values.put("displacement", List.of(new ProgramValue<>(ProgramValueTypes.VECTOR, new ProgramVector(1, 2, 3))));
        values.put("seconds", List.of(new ProgramValue<>(ProgramValueTypes.FLOAT, .125)));
        var config = new ProgramStructureMovementNodes.Configuration(1);
        assertEquals(ProgramNodeStep.Directive.RETRY,
                ProgramStructureGroupExecutors.move(context, config, new ProgramInputView(values)).directive());
        assertNotNull(runtime.request);
        assertEquals(3, runtime.request.durationTicks());

        ProgramStructureGroupExecutors.move(context, config, new ProgramInputView(Map.of()));
        var done = ProgramStructureGroupExecutors.move(context, config, new ProgramInputView(Map.of()));
        assertEquals(List.of(TARGET), done.outputs().get("structures").value());
        assertEquals(1, runtime.starts);
        assertNotNull(runtime.request);
        assertEquals(3, runtime.request.durationTicks());
        assertTrue(state.isEmpty());
        values.put("seconds", List.of(new ProgramValue<>(ProgramValueTypes.FLOAT, 10.01)));
        assertThrows(IllegalArgumentException.class,
                () -> ProgramStructureGroupExecutors.move(context, config, new ProgramInputView(values)));
        assertEquals(1, runtime.starts);
    }

    @Test
    void changedReceiptsFailAndSchedulerCleanupReleasesGroupsEvenIfSingleCleanupThrows() {
        var runtime = new Runtime();
        runtime.changeReceipt = true;
        var state = new HashMap<String, Object>();
        var frame = new ProgramExecutionFrame(new ProgramActionTransaction(), runtime);
        var context = new ProgramVmContext(0, new HashMap<>(), state, frame);
        context.enterNode(9, action("accelerator", "rotate_group"));
        ProgramStructureGroupExecutors.rotate(context, false, inputs(List.of(TARGET)));
        assertThrows(ProgramActionFailure.class, () -> ProgramStructureGroupExecutors.rotate(context, false, inputs(List.of(TARGET))));
        assertTrue(state.isEmpty());
        ServerProgramExecution.closeOrientationCommands(frame);
        assertEquals(1, runtime.closes);
        assertEquals(1, runtime.singleCloses, "single force cleanup must run even after attitude cleanup failed");
    }

    @Test
    void allThreeCategoryGraphsSaveRoundTripAndRunTheRealVmWithBoundedGroupInputs() {
        for (var category : CATEGORIES) {
            var definition = AbilityProgramDefinitions.require(Identifier.parse("academy:" + category));
            var setId = CommonProgramNodeCatalog.CollectionDomain.STRUCTURE.id("empty");
            var set = new JsonObject();
            set.addProperty("inputs", 0);
            var graph = new ProgramGraph(List.of(
                    new ProgramGraph.Node(0, BaseAbilityProgramDefinition.entryId(definition.category()), 1, new JsonObject()),
                    new ProgramGraph.Node(1, setId, 1, set),
                    new ProgramGraph.Node(2, action(category, "reset_group"), 1, ProgramStructureOrientationNodes.resetDefaults())),
                    List.of(edge(0, "flow", 2, "flow"), edge(1, "values", 2, "structures")));
            var program = new AbilityProgram(1, UUID.randomUUID(), "groups", definition.category(), graph, ProgramEditorLayout.EMPTY);
            var decoded = ProgramBookCodec.decodeProgram(ProgramBookCodec.encodeProgram(program));
            assertTrue(decoded.valid());
            assertEquals(program, decoded.program());
            var skill = Identifier.parse("academy:" + switch (category) {
                case "accelerator" -> "kinetic_throw";
                case "electromaster" -> "magnet_manipulation";
                default -> "high_speed_jet";
            });
            assertFalse(definition.compile(graph, Set.of()).valid(), "group actions must retain the skill capability gate");
            var compiled = assertCompiled(definition.compile(graph, Set.of(skill)));
            var runtime = new Runtime();
            runtime.emptyCompletes = true;
            var session = new ProgramVm.Session(compiled);
            var result = session.run(0, 1000, definition.executors(), new ProgramExecutionFrame(new ProgramActionTransaction(), runtime));
            assertEquals(ProgramVmResult.Status.COMPLETED, result.status(), result::toString);
            assertEquals(List.of(), runtime.targets);
            assertEquals(0, runtime.polls);
        }
    }

    private static final class Runtime implements ProgramStructureGroupRuntime, ProgramStructureOrientationRuntime, ProgramTargetResolver, ProgramStructureControlRuntime {
        int starts, polls, closes, singleCloses;
        boolean changeReceipt, emptyCompletes;
        @Nullable UUID receipt;
        @Nullable List<ProgramStructureReference> targets;
        @Nullable ProgramStructureMoveRequest request;

        @Override
        public Optional<ProgramStructureReference> lookStructureTarget() {
            return Optional.of(TARGET);
        }

        @Override
        public Optional<ProgramVector> defaultStructureDisplacement() {
            return Optional.of(new ProgramVector(1, 2, 3));
        }

        @Override
        public Optional<ProgramWorldPosition> positionOf(@Nullable Object entity) {
            return Optional.empty();
        }

        @Override
        public Optional<ProgramDirection> lookDirectionOf(@Nullable Object entity) {
            return Optional.empty();
        }

        @Override
        public List<?> entitiesAround(ProgramWorldPosition center, double radius) {
            return List.of();
        }

        @Override
        public Optional<ProgramBlockPosition> raycastBlock(ProgramWorldPosition origin, ProgramDirection direction, double distance) {
            return Optional.empty();
        }

        private Operation start(List<ProgramStructureReference> targets) {
            starts++;
            this.targets = targets;
            receipt = UUID.randomUUID();
            return targets.isEmpty() && emptyCompletes ? Operation.completed("empty") : Operation.pending(receipt, "pending");
        }

        @Override
        public Operation rotateStructures(List<ProgramStructureReference> targets, ProgramStructurePose pose) {
            return start(targets);
        }

        @Override
        public Operation moveStructures(List<ProgramStructureReference> targets, ProgramStructureMoveRequest request) {
            assertEquals(new ProgramVector(1, 2, 3), request.displacement());
            this.request = request;
            return start(targets);
        }

        @Override
        public Operation resetStructures(List<ProgramStructureReference> targets, ResetRequest request) {
            return start(targets);
        }

        @Override
        public Operation spinStructures(List<ProgramStructureReference> targets, SpinRequest request) {
            return start(targets);
        }

        @Override
        public Operation structureGroupStatus(UUID receipt) {
            assertEquals(this.receipt, receipt);
            polls++;
            return polls < 2 ? Operation.pending(changeReceipt ? UUID.randomUUID() : receipt, "pending") : Operation.completed("done");
        }

        @Override
        public void closeOrientationCommands() {
            throw new IllegalStateException("injected single command cleanup failure");
        }

        @Override
        public void closeStructureGroups() {
            closes++;
        }

        @Override
        public void closeStructureControls() {
            singleCloses++;
        }
    }
}
