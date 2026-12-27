package org.academy.internal.common.ability.program;

import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.ability.program.compile.ProgramBookCodec;
import org.academy.internal.common.ability.program.editor.ProgramEditorDocument;
import org.academy.internal.common.ability.program.editor.ProgramPackageSelection;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.api.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ProgramPackageVmTest {
    private static final ResourceLocation CATEGORY = ResourceLocation.parse("academy:accelerator");
    private static final ResourceLocation WRITE = ResourceLocation.parse("academy:program/core/action/factor_variable_set");

    @Test
    void unifiedCollectionAcceptsNumbersTextAndVectorsInInsertionOrder() {
        var single = core("collection/factor_single");
        var add = core("collection/factor_add");
        var initial = program(List.of(node(1, org.academy.internal.common.ability.program.registry.BaseAbilityProgramDefinition.entryId(org.academy.AcademyCraft.academy("accelerator"))),
                        node(2, CommonProgramNodeIds.FLOAT_CONSTANT, "value", -1.75),
                        node(3, CommonProgramNodeIds.TEXT_CONSTANT, "value", "label"),
                        node(4, CommonProgramNodeIds.VECTOR_CONSTRUCT),
                        node(5, single), node(6, add), node(7, add), node(8, WRITE, "name", "mixed")),
                List.of(edge(1, "flow", 8, "flow"), edge(2, "value", 4, "x"), edge(2, "value", 4, "y"),
                        edge(2, "value", 4, "z"), edge(2, "value", 5, "value"),
                        edge(5, "result", 6, "collection"), edge(3, "value", 6, "value"),
                        edge(6, "result", 7, "collection"), edge(4, "vector", 7, "value"),
                        edge(7, "result", 8, "value")));
        var definition = AbilityProgramDefinitions.require(CATEGORY);
        var vm = session(initial);
        assertEquals(ProgramVmResult.Status.COMPLETED, vm.run(0, 100, definition.executors(), null).status());
        assertEquals(new ProgramFactor.Collection(List.of(new ProgramFactor.Numeric(-1.75),
                        new ProgramFactor.Text("label"), new ProgramFactor.Vector(new ProgramVector(-1.75, -1.75, -1.75)))),
                vm.variables().get("mixed").value());
    }

    @Test
    void eventEntityRemainsLatchedWhenTheFlowResumesAfterLaunch() {
        var launch = CommonProgramNodeIds.TRIGGER_OWNED_PROJECTILE;
        var wait = ProgramFactorCatalog.variant(CommonProgramNodeIds.WAIT);
        var graph = program(List.of(node(1, launch), node(2, wait),
                        node(3, CommonProgramNodeIds.FLOAT_CONSTANT, "value", 2.0),
                        node(4, WRITE, "name", "shot")),
                List.of(edge(1, "flow", 2, "flow"), edge(3, "value", 2, "ticks"),
                        edge(2, "flow", 4, "flow"), edge(1, "projectile", 4, "value")));
        var vm = session(graph);
        var shot = new ProgramFactor.Entity(UUID.randomUUID());
        ProgramNodeExecutor<Object> event = (unused, unused2, unused3) -> ProgramNodeStep.next("flow",
                Map.of("projectile", new ProgramValue<>(ProgramValueTypes.FACTOR, shot)));
        var executors = AbilityProgramDefinitions.require(CATEGORY).executors();
        var frame = frame(graph, Map.of());
        assertEquals(ProgramVmResult.Status.SUSPENDED,
                vm.run(0, 100, id -> id.equals(launch) ? event : executors.find(id), frame).status());
        assertEquals(ProgramVmResult.Status.COMPLETED, vm.run(2, 100, executors, frame).status());
        assertEquals(shot, vm.variables().get("shot").value());
    }

    @Test
    void unifiedWaitFloorsDoubleTicksBeforeExecutingTheOriginalWaitBehavior() {
        var wait = org.academy.internal.common.ability.program.ProgramFactorCatalog.variant(CommonProgramNodeIds.WAIT);
        var initial = program(List.of(node(1, org.academy.internal.common.ability.program.registry.BaseAbilityProgramDefinition.entryId(org.academy.AcademyCraft.academy("accelerator"))),
                        node(2, CommonProgramNodeIds.FLOAT_CONSTANT, "value", 2.9), node(3, wait),
                        node(4, core("flow/end_run"))),
                List.of(edge(1, "flow", 3, "flow"), edge(2, "value", 3, "ticks"), edge(3, "flow", 4, "flow")));
        var definition = AbilityProgramDefinitions.require(CATEGORY);
        var frame = frame(initial, Map.of());
        var vm = session(initial);
        assertEquals(ProgramVmResult.Status.SUSPENDED, vm.run(0, 100, definition.executors(), frame).status());
        assertEquals(ProgramVmResult.Status.SUSPENDED, vm.run(1, 100, definition.executors(), frame).status());
        assertEquals(ProgramVmResult.Status.COMPLETED, vm.run(2, 100, definition.executors(), frame).status());
    }

    @Test
    void dataSelectionSurvivesTheBookCodecAndFeedsItsOriginalConsumer() {
        var initial = program(List.of(node(1, org.academy.internal.common.ability.program.registry.BaseAbilityProgramDefinition.entryId(org.academy.AcademyCraft.academy("accelerator"))),
                        node(2, CommonProgramNodeIds.FLOAT_CONSTANT, "value", 19.5),
                        node(3, core("logic/factor_arithmetic"), "operator", "add"), node(4, WRITE, "name", "result")),
                List.of(edge(1, "flow", 4, "flow"), edge(2, "value", 3, "left"),
                        edge(2, "value", 3, "right"), edge(3, "result", 4, "value")));
        var definition = AbilityProgramDefinitions.require(CATEGORY);
        var packed = ProgramPackageSelection.pack(new ProgramEditorDocument(initial, definition, Set.of()), Set.of(3), "number");
        assertEquals(ProgramPackageNodes.QUERY, packed.replacement().graph().nodes().getLast().type());
        var original = ProgramBook.empty(1).replaceSlot(0, packed.replacement()).withPackages(Map.of("number", packed.item()));
        var decoded = ProgramBookCodec.decode(ProgramBookCodec.encode(original));
        assertTrue(decoded.valid());
        assertEquals(original, decoded.book());
        var session = session(decoded.book().slot(0).program());
        var frame = frame(packed.replacement(), decoded.book().packages());
        var result = session.run(0, 100, definition.executors(), frame);
        assertEquals(ProgramVmResult.Status.COMPLETED, result.status(), result.toString());
        assertEquals(new ProgramFactor.Numeric(39), session.variables().get("result").value());
    }

    @Test
    void flowPackageResumesAfterWaitingAndReportsMissingPackages() {
        var initial = program(List.of(node(1, org.academy.internal.common.ability.program.registry.BaseAbilityProgramDefinition.entryId(org.academy.AcademyCraft.academy("accelerator"))), node(2, CommonProgramNodeIds.WAIT),
                        node(3, CommonProgramNodeIds.INTEGER_CONSTANT, "value", 3)),
                List.of(edge(1, "flow", 2, "flow"), edge(3, "value", 2, "ticks")));
        var definition = AbilityProgramDefinitions.require(CATEGORY);
        var packed = ProgramPackageSelection.pack(new ProgramEditorDocument(initial, definition, Set.of()), Set.of(2), "wait");
        var session = session(packed.replacement());
        var frame = frame(packed.replacement(), Map.of("wait", packed.item()));
        assertEquals(ProgramVmResult.Status.SUSPENDED, session.run(0, 100, definition.executors(), frame).status());
        assertEquals(ProgramVmResult.Status.SUSPENDED, session.run(2, 100, definition.executors(), frame).status());
        assertEquals(ProgramVmResult.Status.COMPLETED, session.run(3, 100, definition.executors(), frame).status());
        var missing = session(packed.replacement()).run(0, 100, definition.executors(), frame(packed.replacement(), Map.of()));
        assertEquals(ProgramVmResult.Status.FAILED, missing.status());
        assertEquals(ProgramVmDiagnostic.ACTION_UNAVAILABLE, missing.diagnostic());
    }

    @Test
    void packageRejoinsTheBranchThatEnteredItAfterSuspending() {
        var definition = AbilityProgramDefinitions.require(CATEGORY);
        for (boolean choice : List.of(true, false)) {
            var condition = new JsonObject();
            condition.addProperty("value", choice);
            var initial = program(List.of(node(1, org.academy.internal.common.ability.program.registry.BaseAbilityProgramDefinition.entryId(org.academy.AcademyCraft.academy("accelerator"))),
                            node(2, CommonProgramNodeIds.BRANCH),
                            new ProgramGraph.Node(3, CommonProgramNodeIds.BOOLEAN_CONSTANT, 1, condition),
                            node(4, CommonProgramNodeIds.WAIT), node(5, CommonProgramNodeIds.WAIT),
                            node(6, CommonProgramNodeIds.INTEGER_CONSTANT, "value", 2),
                            node(7, CommonProgramNodeIds.INTEGER_CONSTANT, "value", 4),
                            node(8, WRITE, "name", "left"), node(9, WRITE, "name", "right"),
                            node(10, CommonProgramNodeIds.FLOAT_CONSTANT, "value", 2.0)),
                    List.of(edge(1, "flow", 2, "flow"), edge(3, "value", 2, "condition"),
                            edge(2, "true", 4, "flow"), edge(2, "false", 5, "flow"),
                            edge(6, "value", 4, "ticks"), edge(7, "value", 5, "ticks"),
                            edge(4, "flow", 8, "flow"), edge(5, "flow", 9, "flow"),
                            edge(10, "value", 8, "value"), edge(10, "value", 9, "value")));
            var packed = ProgramPackageSelection.pack(new ProgramEditorDocument(initial, definition, Set.of()),
                    Set.of(4, 5), "branches");
            var packages = Map.of("branches", packed.item());
            assertTrue(ProgramPackageValidation.valid(packages, definition, Set.of()));
            assertEquals(List.of("entry_1", "entry_2"), flowNames(packed.item().inputs()));
            assertEquals(List.of("exit_1", "exit_2"), flowNames(packed.item().outputs()));
            var vm = session(packed.replacement());
            var frame = frame(packed.replacement(), packages);
            assertEquals(ProgramVmResult.Status.SUSPENDED, vm.run(0, 100, definition.executors(), frame).status());
            assertEquals(ProgramVmResult.Status.COMPLETED, vm.run(choice ? 2 : 4, 100, definition.executors(), frame).status());
            assertEquals(Set.of(choice ? "left" : "right"), vm.variables().keySet());
        }
    }

    @Test
    void flowPackageOnlyNeedsTheCapturedValueConsumedByTheChosenBranch() {
        var definition = AbilityProgramDefinitions.require(CATEGORY);
        var sample = core("state/factor_sample");
        for (boolean choice : List.of(true, false)) {
            var condition = new JsonObject();
            condition.addProperty("value", choice);
            var initial = program(List.of(node(1, org.academy.internal.common.ability.program.registry.BaseAbilityProgramDefinition.entryId(org.academy.AcademyCraft.academy("accelerator"))),
                            node(2, CommonProgramNodeIds.BRANCH),
                            new ProgramGraph.Node(3, CommonProgramNodeIds.BOOLEAN_CONSTANT, 1, condition),
                            node(4, sample), node(5, sample), node(6, WRITE, "name", "left"),
                            node(7, WRITE, "name", "right"),
                            node(8, CommonProgramNodeIds.FLOAT_CONSTANT, "value", 1),
                            node(9, CommonProgramNodeIds.FLOAT_CONSTANT, "value", 2)),
                    List.of(edge(1, "flow", 2, "flow"), edge(3, "value", 2, "condition"),
                            edge(2, "true", 4, "flow"), edge(2, "false", 5, "flow"),
                            edge(8, "value", 4, "value"), edge(9, "value", 5, "value"),
                            edge(4, "flow", 6, "flow"), edge(5, "flow", 7, "flow"),
                            edge(4, "value", 6, "value"), edge(5, "value", 7, "value")));
            var packed = pack(initial, Set.of(6, 7), "branches");
            var outer = packed.replacement();
            var vm = session(outer);
            var result = vm.run(0, 200, definition.executors(), frame(outer, Map.of("branches", packed.item())));
            assertEquals(ProgramVmResult.Status.COMPLETED, result.status(), result.toString());
            assertEquals(Map.of(choice ? "left" : "right", factor(choice ? 1 : 2)), vm.variables());
        }
    }

    @Test
    void packagedTraversalSkipsUnwiredBranchAndOmitsUnavailableOptionalOutputs() {
        var definition = AbilityProgramDefinitions.require(CATEGORY);
        var single = core("collection/factor_single");
        var add = core("collection/factor_add");
        var foreach = core("collection/factor_foreach");
        var compare = core("logic/factor_numeric_compare");
        var nearest = core("collection/factor_at");
        var initial = program(List.of(node(1, org.academy.internal.common.ability.program.registry.BaseAbilityProgramDefinition.entryId(org.academy.AcademyCraft.academy("accelerator"))),
                        node(2, CommonProgramNodeIds.FLOAT_CONSTANT, "value", 1),
                        node(3, CommonProgramNodeIds.FLOAT_CONSTANT, "value", 2),
                        node(4, single), node(5, add), node(6, foreach, "kind", "any"),
                        node(7, compare, "operator", "equal"), node(8, CommonProgramNodeIds.BRANCH),
                        node(9, WRITE, "name", "hit"), node(10, nearest, "kind", "any"),
                        node(11, CommonProgramNodeIds.FLOAT_CONSTANT, "value", 9),
                        node(12, core("spatial/factor_vector_normalize"))),
                List.of(edge(1, "flow", 6, "flow"), edge(2, "value", 4, "value"),
                        edge(4, "result", 5, "collection"), edge(3, "value", 5, "value"),
                        edge(5, "result", 6, "collection"), edge(6, "index", 7, "left"),
                        edge(3, "value", 7, "right"), edge(6, "body", 8, "flow"),
                        edge(7, "result", 8, "condition"), edge(8, "true", 9, "flow"),
                        edge(6, "value", 9, "value"), edge(5, "result", 10, "collection"),
                        edge(11, "value", 10, "index"), edge(10, "value", 12, "vector")));
        var direct = session(initial);
        assertEquals(ProgramVmResult.Status.COMPLETED, direct.run(0, 200, definition.executors(), frame(initial, Map.of())).status());
        assertEquals(new ProgramValue<>(ProgramValueTypes.FACTOR, new ProgramFactor.Numeric(2)), direct.variables().get("hit"));
        var packed = ProgramPackageSelection.pack(new ProgramEditorDocument(initial, definition, Set.of()),
                Set.of(2, 3, 4, 5, 6, 7, 8, 10, 11, 12), "traversal");
        var outer = packed.replacement();
        var vm = session(outer);
        var result = vm.run(0, 200, definition.executors(), frame(outer, Map.of("traversal", packed.item())));
        assertEquals(ProgramVmResult.Status.COMPLETED, result.status(), result.toString());
        assertEquals(direct.variables(), vm.variables());
    }

    @Test
    void packagedTraversalResumesItsExternalBodyInOrderAcrossWaitsAndNestedPackages() {
        var initial = traversal(List.of(node(7, core("query/factor_to_text")),
                        node(8, WRITE, "name", "member"), node(9, CommonProgramNodeIds.WAIT),
                        node(11, CommonProgramNodeIds.INTEGER_CONSTANT, "value", 1)),
                List.of(edge(6, "body", 8, "flow"), edge(6, "index", 7, "value"),
                        edge(7, "text", 8, "name"), edge(6, "value", 8, "value"),
                        edge(8, "flow", 9, "flow"), edge(11, "value", 9, "ticks")));
        var definition = AbilityProgramDefinitions.require(CATEGORY);
        var packed = pack(initial, Set.of(6), "traversal");
        var nested = pack(packed.replacement(), Set.of(packed.callNodeId()), "nested");
        var packages = Map.of("traversal", packed.item(), "nested", nested.item());
        var outer = nested.replacement();
        var vm = session(outer);
        var frame = frame(outer, packages);
        assertEquals(ProgramVmResult.Status.SUSPENDED, vm.run(0, 200, definition.executors(), frame).status());
        assertEquals(Set.of("1.0"), vm.variables().keySet());
        assertEquals(ProgramVmResult.Status.SUSPENDED, vm.run(1, 200, definition.executors(), frame).status());
        assertEquals(Set.of("1.0", "2.0"), vm.variables().keySet());
        assertEquals(ProgramVmResult.Status.COMPLETED, vm.run(2, 200, definition.executors(), frame).status());
        assertEquals(Map.of("1.0", factor(1), "2.0", factor(2), "done", factor(2)), vm.variables());
    }

    @Test
    void traversalControlCrossesThePackageBoundaryInEitherDirection() {
        var definition = AbilityProgramDefinitions.require(CATEGORY);
        for (var control : List.of(CommonProgramNodeIds.BREAK_LOOP, CommonProgramNodeIds.CONTINUE_LOOP)) {
            var initial = traversal(List.of(node(7, control), node(8, WRITE, "name", "last")),
                    List.of(edge(6, "body", 8, "flow"), edge(6, "value", 8, "value"), edge(8, "flow", 7, "flow")));
            for (var selection : List.of(Set.of(6), Set.of(7), Set.of(6, 7, 8))) {
                var packed = pack(initial, selection, "control");
                var outer = packed.replacement();
                var vm = session(outer);
                var result = vm.run(0, 200, definition.executors(), frame(outer, Map.of("control", packed.item())));
                assertEquals(ProgramVmResult.Status.COMPLETED, result.status(), result.toString());
                assertEquals(Map.of("last", factor(control.equals(CommonProgramNodeIds.BREAK_LOOP) ? 1 : 2),
                        "done", factor(2)), vm.variables());
            }
        }
    }

    @Test
    void traversalWithExplicitLoopBackCanBePackedAndKeepsItsCompletionFlow() {
        var initial = traversal(List.of(node(7, WRITE, "name", "last")),
                List.of(edge(6, "body", 7, "flow"), edge(6, "value", 7, "value"), edge(7, "flow", 6, "flow")));
        var definition = AbilityProgramDefinitions.require(CATEGORY);
        var packed = pack(initial, Set.of(6, 7), "traversal");
        var outer = packed.replacement();
        var vm = session(outer);
        var result = vm.run(0, 200, definition.executors(), frame(outer, Map.of("traversal", packed.item())));
        assertEquals(ProgramVmResult.Status.COMPLETED, result.status(), result.toString());
        assertEquals(Map.of("last", factor(2), "done", factor(2)), vm.variables());
    }

    @Test
    void variadicTextInputsKeepTheirOrderAcrossBothSidesOfTheBoundary() {
        var concat = core("query/text_concat");
        var initial = program(List.of(node(1, org.academy.internal.common.ability.program.registry.BaseAbilityProgramDefinition.entryId(org.academy.AcademyCraft.academy("accelerator"))),
                        node(2, CommonProgramNodeIds.TEXT_CONSTANT, "value", "A"),
                        node(3, CommonProgramNodeIds.TEXT_CONSTANT, "value", "B"),
                        node(4, CommonProgramNodeIds.TEXT_CONSTANT, "value", "C"),
                        node(5, concat), node(6, concat), node(7, WRITE, "name", "joined")),
                List.of(edge(1, "flow", 7, "flow"), edge(2, "value", 5, "text"), edge(3, "value", 5, "text"),
                        edge(4, "value", 5, "text"), edge(4, "value", 6, "text"), edge(5, "result", 6, "text"),
                        edge(2, "value", 6, "text"), edge(6, "result", 7, "value")));
        var definition = AbilityProgramDefinitions.require(CATEGORY);
        var packed = pack(initial, Set.of(3, 5), "concat");
        var outer = packed.replacement();
        var vm = session(outer);
        var result = vm.run(0, 200, definition.executors(), frame(outer, Map.of("concat", packed.item())));
        assertEquals(ProgramVmResult.Status.COMPLETED, result.status(), result.toString());
        assertEquals(Map.of("joined", new ProgramValue<>(ProgramValueTypes.FACTOR, new ProgramFactor.Text("CABCA"))),
                vm.variables());
    }

    private static ProgramPackageSelection.Result pack(AbilityProgram program, Set<Integer> selected, String name) {
        return ProgramPackageSelection.pack(new ProgramEditorDocument(program,
                AbilityProgramDefinitions.require(CATEGORY), Set.of()), selected, name);
    }

    private static AbilityProgram traversal(List<ProgramGraph.Node> body, List<ProgramGraph.Edge> bodyEdges) {
        var nodes = new java.util.ArrayList<>(List.of(node(1, org.academy.internal.common.ability.program.registry.BaseAbilityProgramDefinition.entryId(org.academy.AcademyCraft.academy("accelerator"))),
                node(2, CommonProgramNodeIds.FLOAT_CONSTANT, "value", 1),
                node(3, CommonProgramNodeIds.FLOAT_CONSTANT, "value", 2),
                node(4, core("collection/factor_single")), node(5, core("collection/factor_add")),
                node(6, core("collection/factor_foreach"), "kind", "any"), node(10, WRITE, "name", "done")));
        nodes.addAll(body);
        var edges = new java.util.ArrayList<>(List.of(edge(1, "flow", 6, "flow"), edge(2, "value", 4, "value"),
                edge(4, "result", 5, "collection"), edge(3, "value", 5, "value"), edge(5, "result", 6, "collection"),
                edge(6, "done", 10, "flow"), edge(3, "value", 10, "value")));
        edges.addAll(bodyEdges);
        return program(nodes, edges);
    }

    private static ProgramValue<?> factor(double value) {
        return new ProgramValue<>(ProgramValueTypes.FACTOR, new ProgramFactor.Numeric(value));
    }

    private static List<String> flowNames(List<ProgramPackage.Port> ports) {
        return ports.stream().filter(port -> port.type().equals(ProgramValueTypes.FLOW)).map(ProgramPackage.Port::name).toList();
    }

    @Test
    void replacingPackageBodyKeepsItsSignatureAndRejectsSelfCalls() {
        var initial = program(List.of(node(1, org.academy.internal.common.ability.program.registry.BaseAbilityProgramDefinition.entryId(org.academy.AcademyCraft.academy("accelerator"))), node(2, CommonProgramNodeIds.WAIT),
                        node(3, CommonProgramNodeIds.INTEGER_CONSTANT, "value", 3)),
                List.of(edge(1, "flow", 2, "flow"), edge(3, "value", 2, "ticks")));
        var definition = AbilityProgramDefinitions.require(CATEGORY);
        var original = ProgramPackageSelection.pack(new ProgramEditorDocument(initial, definition, Set.of()), Set.of(2), "wait").item();
        var library = Map.of(original.name(), original);
        var body = new ProgramEditorDocument(original.program(), definition, Set.of());
        var moved = body.moveNode(2, 100, 40).orElseThrow();
        assertTrue(ProgramPackageValidation.validReplacement(new ProgramPackage(original.name(), moved.program(),
                original.inputs(), original.outputs()), library, definition, Set.of()));
        assertFalse(ProgramPackageValidation.validReplacement(new ProgramPackage(original.name(), moved.program(),
                List.of(), original.outputs()), library, definition, Set.of()));

        var callConfig = ProgramPackageNodes.callConfig(new ProgramPackageNodes.Call(original.name(), ProgramPackageNodes.Signature.of(original)));
        var source = original.program();
        var replacedNodes = source.graph().nodes().stream().map(node -> node.id() == 2
                ? new ProgramGraph.Node(2, ProgramPackageNodes.CALL, 1, callConfig) : node).toList();
        var replacedEdges = source.graph().edges().stream().map(edge -> edge.to().equals(new ProgramGraph.Endpoint(2, "ticks"))
                ? new ProgramGraph.Edge(edge.from(), new ProgramGraph.Endpoint(2, "input_1")) : edge).toList();
        var recursive = new ProgramPackage(original.name(), program(replacedNodes, replacedEdges), original.inputs(), original.outputs());
        assertTrue(definition.compile(recursive.program(), Set.of()).valid());
        assertFalse(ProgramPackageValidation.validReplacement(recursive, library, definition, Set.of()));
    }

    private static ProgramVm.Session session(AbilityProgram program) {
        var compiled = AbilityProgramDefinitions.require(CATEGORY).compile(program, Set.of());
        assertTrue(compiled.valid(), () -> compiled.diagnostics().toString());
        return new ProgramVm.Session(compiled.program());
    }

    private static ProgramExecutionFrame frame(AbilityProgram program, Map<String, ProgramPackage> packages) {
        var invocation = new ProgramInvocationContext(program.id(), 0, null, null, 0, null, null, null);
        invocation.bindPackages(CATEGORY, packages, Set.of());
        return new ProgramExecutionFrame(ProgramActionTransaction.sequential(), null, invocation, null);
    }

    private static AbilityProgram program(List<ProgramGraph.Node> nodes, List<ProgramGraph.Edge> edges) {
        return new AbilityProgram(AbilityProgram.CURRENT_SCHEMA_VERSION, UUID.randomUUID(), "test", CATEGORY,
                new ProgramGraph(nodes, edges), ProgramEditorLayout.EMPTY);
    }

    private static ProgramGraph.Node node(int id, ResourceLocation type) {
        return new ProgramGraph.Node(id, type, 1, new JsonObject());
    }

    private static ProgramGraph.Node node(int id, ResourceLocation type, String key, Object value) {
        var json = new JsonObject();
        if (value instanceof Number number) json.addProperty(key, number);
        else json.addProperty(key, value.toString());
        return new ProgramGraph.Node(id, type, 1, json);
    }

    private static ProgramGraph.Edge edge(int from, String out, int to, String in) {
        return new ProgramGraph.Edge(new ProgramGraph.Endpoint(from, out), new ProgramGraph.Endpoint(to, in));
    }

    private static ResourceLocation core(String path) {
        return ResourceLocation.parse("academy:program/core/" + path);
    }
}
