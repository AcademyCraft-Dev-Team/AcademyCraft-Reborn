package org.academy.internal.common.ability.program;

import com.google.gson.JsonObject;
import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.program.*;
import org.academy.internal.common.ability.program.compile.ProgramBookCodec;
import org.academy.internal.common.ability.program.editor.ProgramEditorDocument;
import org.academy.internal.common.ability.program.editor.ProgramPackageSelection;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.internal.common.ability.program.registry.PrecisionProgramNodeIds;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ProgramPackageVmTest {
    private static final Identifier CATEGORY = Identifier.parse("academy:mentalout");
    private static final Identifier PACK = Identifier.parse("academy:program/core/value/factor_pack");
    private static final Identifier WRITE = Identifier.parse("academy:program/core/action/factor_variable_set");

    @Test
    void unifiedCollectionAcceptsNumbersTextAndVectorsInInsertionOrder() {
        var single = core("collection/factor_single");
        var add = core("collection/factor_add");
        var initial = program(List.of(node(1, PrecisionProgramNodeIds.ON_CAST),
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
    void unifiedWaitFloorsDoubleTicksBeforeExecutingTheOriginalWaitBehavior() {
        var wait = org.academy.internal.common.ability.program.ProgramFactorCatalog.variant(CommonProgramNodeIds.WAIT);
        var initial = program(List.of(node(1, PrecisionProgramNodeIds.ON_CAST),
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
        var initial = program(List.of(node(1, PrecisionProgramNodeIds.ON_CAST), node(2, CommonProgramNodeIds.INTEGER_CONSTANT,
                        "value", 39), node(3, PACK, "kind", "number"), node(4, WRITE, "name", "result")),
                List.of(edge(1, "flow", 4, "flow"), edge(2, "value", 3, "value"), edge(3, "result", 4, "value")));
        var definition = AbilityProgramDefinitions.require(CATEGORY);
        var packed = ProgramPackageSelection.pack(new ProgramEditorDocument(initial, definition, Set.of()), Set.of(3), "number");
        assertEquals(ProgramPackageNodes.QUERY, packed.replacement().graph().nodes().getLast().type());
        var original = ProgramBook.empty(1).replaceSlot(0, packed.replacement()).withPackages(Map.of("number", packed.item()));
        var decoded = ProgramBookCodec.decode(ProgramBookCodec.encode(original));
        assertTrue(decoded.valid());
        assertEquals(original, decoded.book());
        var session = session(decoded.book().slot(0).program());
        var frame = frame(packed.replacement(), decoded.book().packages());
        assertEquals(ProgramVmResult.Status.COMPLETED, session.run(0, 100, definition.executors(), frame).status());
        assertEquals(new ProgramFactor.Numeric(39), session.variables().get("result").value());
    }

    @Test
    void flowPackageResumesAfterWaitingAndReportsMissingPackages() {
        var initial = program(List.of(node(1, PrecisionProgramNodeIds.ON_CAST), node(2, CommonProgramNodeIds.WAIT),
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
            var initial = program(List.of(node(1, PrecisionProgramNodeIds.ON_CAST),
                            node(2, CommonProgramNodeIds.BRANCH),
                            new ProgramGraph.Node(3, CommonProgramNodeIds.BOOLEAN_CONSTANT, 1, condition),
                            node(4, CommonProgramNodeIds.WAIT), node(5, CommonProgramNodeIds.WAIT),
                            node(6, CommonProgramNodeIds.INTEGER_CONSTANT, "value", 2),
                            node(7, CommonProgramNodeIds.INTEGER_CONSTANT, "value", 4),
                            node(8, WRITE, "name", "left"), node(9, WRITE, "name", "right"),
                            node(10, PACK, "kind", "number")),
                    List.of(edge(1, "flow", 2, "flow"), edge(3, "value", 2, "condition"),
                            edge(2, "true", 4, "flow"), edge(2, "false", 5, "flow"),
                            edge(6, "value", 4, "ticks"), edge(7, "value", 5, "ticks"),
                            edge(4, "flow", 8, "flow"), edge(5, "flow", 9, "flow"),
                            edge(6, "value", 10, "value"), edge(10, "result", 8, "value"),
                            edge(10, "result", 9, "value")));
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

    private static List<String> flowNames(List<ProgramPackage.Port> ports) {
        return ports.stream().filter(port -> port.type().equals(ProgramValueTypes.FLOW)).map(ProgramPackage.Port::name).toList();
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

    private static ProgramGraph.Node node(int id, Identifier type) {
        return new ProgramGraph.Node(id, type, 1, new JsonObject());
    }

    private static ProgramGraph.Node node(int id, Identifier type, String key, Object value) {
        var json = new JsonObject();
        if (value instanceof Number number) json.addProperty(key, number);
        else json.addProperty(key, value.toString());
        return new ProgramGraph.Node(id, type, 1, json);
    }

    private static ProgramGraph.Edge edge(int from, String out, int to, String in) {
        return new ProgramGraph.Edge(new ProgramGraph.Endpoint(from, out), new ProgramGraph.Endpoint(to, in));
    }

    private static Identifier core(String path) {
        return Identifier.parse("academy:program/core/" + path);
    }
}
