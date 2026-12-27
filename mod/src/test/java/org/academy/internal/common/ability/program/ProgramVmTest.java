package org.academy.internal.common.ability.program;

import org.academy.api.common.ability.program.compile.CompiledProgram;
import org.academy.internal.common.ability.program.compile.ProgramCompiler;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;
import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import net.minecraft.resources.ResourceLocation;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.*;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramNodeCatalog;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProgramVmTest {
    private static final ResourceLocation CATEGORY = AcademyCraft.academy("precision");
    private static final ResourceLocation ENTRY = AcademyCraft.academy("test/entry");
    private static final ResourceLocation LOOP = AcademyCraft.academy("test/loop");
    private static final ResourceLocation CALL_LOOP = AcademyCraft.academy("test/call_loop");
    private static final ResourceLocation CONTINUE_LOOP = AcademyCraft.academy("test/continue_loop");
    private static final ResourceLocation BREAK_LOOP = AcademyCraft.academy("test/break_loop");
    private static final ResourceLocation INCREMENT = AcademyCraft.academy("test/increment");
    private static final ResourceLocation YIELD = AcademyCraft.academy("test/yield");
    private static final ResourceLocation STOP = AcademyCraft.academy("test/stop");

    @Test
    void foreachReadsItsFullSelectionOnceAcrossTimeSlices() {
        var source = AcademyCraft.academy("test/selection");
        var foreach = AcademyCraft.academy("program/core/collection/factor_foreach");
        var types = nodeTypes();
        ProgramFactorNodes.registerTypes(types);
        types.put(source, type(ProgramNodeRole.QUERY, new ProgramNodeSchema(List.of(),
                List.of(ProgramPortDefinition.output("value", ProgramValueTypes.FACTOR_COLLECTION)))));
        var config = new JsonObject();
        config.addProperty("kind", "any");
        var graph = new ProgramGraph(List.of(node(1, ENTRY), node(2, source),
                new ProgramGraph.Node(3, foreach, 1, config), node(4, INCREMENT)), List.of(
                edge(1, "flow", 3, "flow"), edge(2, "value", 3, "collection"), edge(3, "body", 4, "flow")));
        var compiled = ProgramCompiler.compile(graph, new ProgramCompileContext(CATEGORY, Set.of(), ProgramLimits.DEFAULT),
                types::get);
        assertTrue(compiled.valid(), () -> compiled.diagnostics().toString());
        var selection = new ProgramFactor.Collection(java.util.stream.IntStream.range(0, ProgramFactor.Collection.MAX_MEMBERS)
                .<ProgramFactor>mapToObj(ProgramFactor.Numeric::new).toList());
        var reads = new AtomicInteger();
        var executors = executors();
        ProgramFactorNodes.registerExecutors(executors);
        executors.put(source, (unused, unused2, unused3) -> {
            reads.incrementAndGet();
            return ProgramNodeStep.data(Map.of("value", new ProgramValue<>(ProgramValueTypes.FACTOR_COLLECTION, selection)));
        });
        var session = new ProgramVm.Session(compiled.program());
        var result = session.run(0, 128, executors::get, null);
        assertEquals(ProgramVmResult.Status.FUEL_EXHAUSTED, result.status());
        for (int tick = 1; tick < 40 && result.status() == ProgramVmResult.Status.FUEL_EXHAUSTED; tick++) {
            result = session.run(tick, 128, executors::get, null);
        }
        assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
        assertEquals(1_024, session.variables().get("counter").value());
        assertEquals(1, reads.get());
    }

    @Test
    void recordsExecutedBranchPathForInvocation() {
        var graph = new ProgramGraph(
                List.of(node(1, ENTRY), node(2, LOOP), node(3, INCREMENT), node(4, STOP)),
                List.of(edge(1, "flow", 2, "flow"), edge(2, "body", 3, "flow"),
                        edge(3, "flow", 2, "flow"), edge(2, "done", 4, "flow")));
        var invocation = new ProgramInvocationContext(UUID.randomUUID(), 0,
                null, null, 0L, null, null, null);
        var frame = new ProgramExecutionFrame(ProgramActionTransaction.sequential(), null, invocation, null);
        var result = new ProgramVm.Session(compile(graph)).run(0, 30, executors()::get, frame);

        assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
        assertEquals(1, invocation.runTrace().steps().getFirst().nodeId());
        assertTrue(invocation.runTrace().steps().stream()
                .anyMatch(step -> step.nodeId() == 2 && step.flowOutput().equals("body")));
        assertTrue(invocation.runTrace().steps().stream()
                .anyMatch(step -> step.nodeId() == 2 && step.flowOutput().equals("done")));
        assertEquals(4, invocation.runTrace().steps().getLast().nodeId());
    }

    @Test
    void deferredInvocationReportsItsFinalTraceOnce() {
        var graph = new ProgramGraph(
                List.of(node(1, ENTRY), node(2, YIELD), node(3, STOP)),
                List.of(edge(1, "flow", 2, "flow"), edge(2, "flow", 3, "flow")));
        var invocation = new ProgramInvocationContext(UUID.randomUUID(), 0,
                null, null, 0L, null, null, null);
        var frame = new ProgramExecutionFrame(ProgramActionTransaction.sequential(), null, invocation, null);
        var session = new ProgramVm.Session(compile(graph));
        var callbacks = new AtomicInteger();

        assertEquals(ProgramVmResult.Status.SUSPENDED,
                session.run(100, 10, executors()::get, frame).status());
        invocation.onRunComplete(result -> {
            assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
            assertEquals(3, invocation.runTrace().steps().getLast().nodeId());
            callbacks.incrementAndGet();
        });
        assertEquals(ProgramVmResult.Status.SUSPENDED,
                session.run(102, 10, executors()::get, frame).status());
        assertEquals(ProgramVmResult.Status.COMPLETED,
                session.run(103, 10, executors()::get, frame).status());
        session.run(104, 10, executors()::get, frame);
        assertEquals(1, callbacks.get());
    }

    @Test
    void factorSelectResolvesOnlyTheChosenBranch() {
        var select = AcademyCraft.academy("program/core/logic/factor_select");
        var condition = AcademyCraft.academy("test/condition");
        var source = AcademyCraft.academy("test/factor_source");
        var types = nodeTypes();
        ProgramFactorNodes.registerTypes(types);
        types.put(condition, type(ProgramNodeRole.VALUE, new ProgramNodeSchema(List.of(),
                List.of(ProgramPortDefinition.output("value", ProgramValueTypes.BOOLEAN)))));
        types.put(source, type(ProgramNodeRole.QUERY, new ProgramNodeSchema(List.of(),
                List.of(ProgramPortDefinition.output("value", ProgramValueTypes.FACTOR)))));
        types.put(INCREMENT, type(ProgramNodeRole.ACTION, new ProgramNodeSchema(List.of(
                ProgramPortDefinition.requiredInput("flow", ProgramValueTypes.FLOW),
                ProgramPortDefinition.requiredInput("value", ProgramValueTypes.FACTOR)), List.of(flowOutput("flow")))));
        var graph = new ProgramGraph(List.of(node(1, ENTRY), node(2, condition), node(3, source), node(4, source),
                node(5, select), node(6, INCREMENT)), List.of(edge(1, "flow", 6, "flow"),
                edge(4, "value", 5, "false_value"), edge(3, "value", 5, "true_value"),
                edge(2, "value", 5, "condition"), edge(5, "value", 6, "value")));
        var compiled = ProgramCompiler.compile(graph,
                new ProgramCompileContext(CATEGORY, Set.of(), ProgramLimits.DEFAULT), types::get);
        assertTrue(compiled.valid(), () -> compiled.diagnostics().toString());
        for (var flag : List.of(true, false)) {
            int chosen = flag ? 3 : 4;
            var executors = executors();
            ProgramFactorNodes.registerExecutors(executors);
            executors.put(condition, (unused, unused2, unused3) ->
                    ProgramNodeStep.data(Map.of("value", new ProgramValue<>(ProgramValueTypes.BOOLEAN, flag))));
            executors.put(source, (context, unused, unused2) -> {
                assertEquals(chosen, context.nodeId());
                return ProgramNodeStep.data(Map.of("value",
                        new ProgramValue<>(ProgramValueTypes.FACTOR, new ProgramFactor.Numeric(context.nodeId()))));
            });
            executors.put(INCREMENT, (unused, unused2, inputs) -> {
                assertEquals(new ProgramFactor.Numeric(chosen), inputs.require("value", ProgramValueTypes.FACTOR).value());
                return ProgramNodeStep.next("flow");
            });
            var result = new ProgramVm.Session(compiled.program()).run(0, 5, executors::get, null);
            assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
        }
    }

    @Test
    void retryUsesOriginalInputsEvenWhenAWorldQueryChanges() {
        var source = AcademyCraft.academy("test/disappearing_source");
        var types = nodeTypes();
        types.put(source, type(ProgramNodeRole.VALUE, new ProgramNodeSchema(List.of(),
                List.of(ProgramPortDefinition.output("value", ProgramValueTypes.BOOLEAN)))));
        types.put(INCREMENT, type(ProgramNodeRole.ACTION, new ProgramNodeSchema(List.of(
                ProgramPortDefinition.requiredInput("flow", ProgramValueTypes.FLOW),
                ProgramPortDefinition.requiredInput("target", ProgramValueTypes.BOOLEAN)),
                List.of(flowOutput("flow")))));
        var graph = new ProgramGraph(List.of(node(1, ENTRY), node(2, source), node(3, INCREMENT)),
                List.of(edge(1, "flow", 3, "flow"), edge(2, "value", 3, "target")));
        var compiled = ProgramCompiler.compile(graph,
                new ProgramCompileContext(CATEGORY, Set.of(), ProgramLimits.DEFAULT), types::get);
        assertTrue(compiled.valid(), () -> compiled.diagnostics().toString());
        var queries = new AtomicInteger();
        var visits = new AtomicInteger();
        var executors = executors();
        executors.put(source, (context, config, inputs) ->
                ProgramNodeStep.data(queries.getAndIncrement() == 0
                        ? Map.of("value", new ProgramValue<>(ProgramValueTypes.BOOLEAN, true)) : Map.of()));
        executors.put(INCREMENT, (context, config, inputs) -> {
            assertEquals(true, inputs.require("target", ProgramValueTypes.BOOLEAN).value());
            return visits.getAndIncrement() == 0 ? ProgramNodeStep.retry(1) : ProgramNodeStep.next("flow");
        });
        var session = new ProgramVm.Session(compiled.program());
        assertEquals(ProgramVmResult.Status.SUSPENDED, session.run(40, 16, executors::get, null).status());
        assertEquals(ProgramVmResult.Status.COMPLETED, session.run(41, 16, executors::get, null).status());
        assertEquals(1, queries.get());
    }

    @Test
    void dataNodeFailuresIdentifyTheSourceInsteadOfTheConsumingAction() {
        var sourceId = AcademyCraft.academy("test/broken_data");
        var types = nodeTypes();
        types.put(sourceId, type(ProgramNodeRole.VALUE, new ProgramNodeSchema(List.of(),
                List.of(ProgramPortDefinition.output("value", ProgramValueTypes.BOOLEAN)))));
        types.put(INCREMENT, type(ProgramNodeRole.ACTION, new ProgramNodeSchema(
                List.of(ProgramPortDefinition.optionalInput("flow", ProgramValueTypes.FLOW),
                        ProgramPortDefinition.requiredInput("condition", ProgramValueTypes.BOOLEAN)),
                List.of(flowOutput("flow")))));
        var graph = new ProgramGraph(List.of(node(1, ENTRY), node(2, INCREMENT), node(7, sourceId)),
                List.of(edge(1, "flow", 2, "flow"), edge(7, "value", 2, "condition")));
        var compiled = ProgramCompiler.compile(graph,
                new ProgramCompileContext(CATEGORY, Set.of(), ProgramLimits.DEFAULT), types::get);
        assertTrue(compiled.valid(), () -> compiled.diagnostics().toString());
        var executors = executors();
        executors.put(sourceId, (context, configuration, inputs) -> {
            throw new ArithmeticException("Program float result is not finite");
        });
        var result = new ProgramVm.Session(compiled.program()).run(0, 10, executors::get, null);
        assertEquals(7, result.nodeId());
        assertEquals(ProgramVmDiagnostic.NON_FINITE_RESULT, result.diagnostic());
    }

    @Test
    void malformedDataOutputAndMissingExecutorIdentifyTheProducerPort() {
        var sourceId = AcademyCraft.academy("test/malformed_data");
        var types = nodeTypes();
        types.put(sourceId, type(ProgramNodeRole.VALUE, new ProgramNodeSchema(List.of(),
                List.of(ProgramPortDefinition.output("value", ProgramValueTypes.BOOLEAN)))));
        types.put(INCREMENT, type(ProgramNodeRole.ACTION, new ProgramNodeSchema(
                List.of(ProgramPortDefinition.optionalInput("flow", ProgramValueTypes.FLOW),
                        ProgramPortDefinition.requiredInput("condition", ProgramValueTypes.BOOLEAN)),
                List.of(flowOutput("flow")))));
        var graph = new ProgramGraph(List.of(node(1, ENTRY), node(2, INCREMENT), node(7, sourceId)),
                List.of(edge(1, "flow", 2, "flow"), edge(7, "value", 2, "condition")));
        var compiled = ProgramCompiler.compile(graph,
                new ProgramCompileContext(CATEGORY, Set.of(), ProgramLimits.DEFAULT), types::get);
        assertTrue(compiled.valid(), () -> compiled.diagnostics().toString());
        var executors = executors();
        assertEquals(new ProgramVmResult(ProgramVmResult.Status.FAILED, 7,
                        ProgramVmDiagnostic.MISSING_EXECUTOR, "value", null),
                new ProgramVm.Session(compiled.program()).run(0, 10, executors::get, null));

        executors.put(sourceId, (context, configuration, inputs) -> ProgramNodeStep.next("wrong_flow"));
        assertEquals(new ProgramVmResult(ProgramVmResult.Status.FAILED, 7,
                        ProgramVmDiagnostic.INVALID_FLOW_OUTPUT, "wrong_flow", null),
                new ProgramVm.Session(compiled.program()).run(0, 10, executors::get, null));

        executors.put(sourceId, (context, configuration, inputs) -> ProgramNodeStep.data(
                Map.of("wrong_port", new ProgramValue<>(ProgramValueTypes.BOOLEAN, true))));
        assertEquals(new ProgramVmResult(ProgramVmResult.Status.FAILED, 7,
                        ProgramVmDiagnostic.INVALID_OUTPUT, "wrong_port", null),
                new ProgramVm.Session(compiled.program()).run(0, 10, executors::get, null));
    }

    @Test
    void distinguishesEmptyFactorsFromWrongTypesAtTheReceivingPort() {
        var sourceId = AcademyCraft.academy("test/factor_source");
        var types = nodeTypes();
        types.put(sourceId, type(ProgramNodeRole.VALUE, new ProgramNodeSchema(List.of(),
                List.of(ProgramPortDefinition.output("value", ProgramValueTypes.FACTOR)))));
        types.put(INCREMENT, type(ProgramNodeRole.ACTION, new ProgramNodeSchema(
                List.of(ProgramPortDefinition.optionalInput("flow", ProgramValueTypes.FLOW),
                        ProgramPortDefinition.requiredInput("to", ProgramValueTypes.VECTOR)),
                List.of(flowOutput("flow")))));
        var graph = new ProgramGraph(List.of(node(1, ENTRY), node(2, INCREMENT), node(7, sourceId)),
                List.of(edge(1, "flow", 2, "flow"), edge(7, "value", 2, "to")));
        var compiled = ProgramCompiler.compile(graph,
                new ProgramCompileContext(CATEGORY, Set.of(), ProgramLimits.DEFAULT), types::get);
        assertTrue(compiled.valid(), () -> compiled.diagnostics().toString());
        var executors = executors();
        executors.put(sourceId, (unused, unused2, unused3) -> ProgramNodeStep.data(Map.of(
                "value", new ProgramValue<>(ProgramValueTypes.FACTOR, ProgramFactor.Empty.INSTANCE))));
        var empty = new ProgramVm.Session(compiled.program()).run(0, 10, executors::get, null);
        assertEquals(new ProgramVmResult(ProgramVmResult.Status.FAILED, 2,
                ProgramVmDiagnostic.EMPTY_FACTOR_INPUT, "to", null), empty);

        executors.put(sourceId, (unused, unused2, unused3) -> ProgramNodeStep.data(Map.of(
                "value", new ProgramValue<>(ProgramValueTypes.FACTOR, new ProgramFactor.Numeric(10)))));
        var mismatched = new ProgramVm.Session(compiled.program()).run(0, 10, executors::get, null);
        assertEquals(new ProgramVmResult(ProgramVmResult.Status.FAILED, 2,
                ProgramVmDiagnostic.FACTOR_TYPE_MISMATCH, "to", "program_type/vector"), mismatched);
    }

    @Test
    void rejectsInvalidStrengthWithTheInputAndAllowedRange() {
        var sourceId = AcademyCraft.academy("test/strength_source");
        var types = nodeTypes();
        types.put(sourceId, type(ProgramNodeRole.VALUE, new ProgramNodeSchema(List.of(),
                List.of(ProgramPortDefinition.output("value", ProgramValueTypes.INTEGER)))));
        types.put(INCREMENT, type(AcceleratorProgramNodeCatalog.StrengthConfiguration.CODEC,
                ProgramNodeRole.ACTION, new ProgramNodeSchema(
                        List.of(ProgramPortDefinition.optionalInput("flow", ProgramValueTypes.FLOW)),
                        List.of(flowOutput("flow")))));
        var configuration = new JsonObject();
        configuration.addProperty("strength", 0);
        var graph = new ProgramGraph(
                List.of(node(1, ENTRY), new ProgramGraph.Node(2, INCREMENT, 1, configuration), node(7, sourceId)),
                List.of(edge(1, "flow", 2, "flow"), edge(7, "value", 2, "strength")));
        var compiled = ProgramCompiler.compile(graph,
                new ProgramCompileContext(CATEGORY, Set.of(), ProgramLimits.DEFAULT), types::get);
        assertTrue(compiled.valid(), () -> compiled.diagnostics().toString());
        var executors = executors();
        executors.put(sourceId, (unused, unused2, unused3) -> ProgramNodeStep.data(Map.of(
                "value", new ProgramValue<>(ProgramValueTypes.INTEGER, 10))));
        var result = new ProgramVm.Session(compiled.program()).run(0, 10, executors::get, null);
        assertEquals(new ProgramVmResult(ProgramVmResult.Status.FAILED, 2,
                ProgramVmDiagnostic.CONFIGURATION_INPUT_RANGE, "strength", "10:0:2"), result);
    }

    @Test
    void reportsSpecificExecutorFailureAndItsNode() {
        var session = new ProgramVm.Session(compile(new ProgramGraph(
                List.of(node(1, ENTRY), node(2, INCREMENT)),
                List.of(edge(1, "flow", 2, "flow")))));
        var executors = executors();
        executors.put(INCREMENT, (context, configuration, inputs) -> {
            throw new ArithmeticException("/ by zero");
        });
        var result = session.run(0, 10, executors::get, null);
        assertEquals(ProgramVmResult.Status.FAILED, result.status());
        assertEquals(2, result.nodeId());
        assertEquals(ProgramVmDiagnostic.DIVISION_BY_ZERO, result.diagnostic());
    }

    @Test
    void typedActionRejectionSurvivesSettlementWithoutExposingNativeExceptionDetails() {
        var session = new ProgramVm.Session(compile(new ProgramGraph(
                List.of(node(1, ENTRY), node(2, INCREMENT)),
                List.of(edge(1, "flow", 2, "flow")))));
        var transaction = ProgramActionTransaction.sequential();
        var frame = new ProgramExecutionFrame(transaction, null);
        var executors = executors();
        executors.put(INCREMENT, (context, configuration, inputs) -> {
            frame.stage(context, new ProgramActionTransaction.ProgramAction() {
                @Override
                public void validate() {
                    throw new IllegalStateException("Internal extension bridge details",
                            new ProgramActionRejection(ProgramActionRejection.Reason.CONFLICTING_INPUTS,
                                    new IllegalArgumentException("Internal native implementation details")));
                }

                @Override
                public ProgramActionTransaction.Undo apply() {
                    throw new AssertionError("Rejected validation must not apply");
                }
            });
            return ProgramNodeStep.next("flow");
        });

        var result = session.run(0, 10, executors::get, frame);

        assertEquals(ProgramVmResult.Status.FAILED, result.status());
        assertEquals(2, result.nodeId());
        assertEquals(ProgramVmDiagnostic.ACTION_INPUT_CONFLICT, result.diagnostic());
        assertEquals(ProgramVmDiagnostic.ACTION_INPUT_CONFLICT,
                AbilityProgramManager.actionDiagnostic(transaction.abort().cause()));
        assertNull(result.detail());
        assertNull(result.port());
    }

    @Test
    void muteAppliesInFlowOrderAcrossSuspensionAndDeferredSettlement() {
        var mute = AcademyCraft.academy("program/core/action/mute");
        var graph = new ProgramGraph(
                List.of(node(1, ENTRY), node(2, INCREMENT), node(3, mute), node(4, YIELD), node(5, INCREMENT)),
                List.of(edge(1, "flow", 2, "flow"), edge(2, "flow", 3, "flow"),
                        edge(3, "flow", 4, "flow"), edge(4, "flow", 5, "flow")));
        var types = nodeTypes();
        var executors = executors();
        ProgramFactorNodes.registerTypes(types);
        ProgramFactorNodes.registerExecutors(executors);
        var compiled = ProgramCompiler.compile(graph,
                new ProgramCompileContext(CATEGORY, Set.of(), ProgramLimits.DEFAULT), types::get);
        assertTrue(compiled.valid(), () -> compiled.diagnostics().toString());
        var session = new ProgramVm.Session(compiled.program());
        var transaction = new ProgramActionTransaction();
        var frame = new ProgramExecutionFrame(transaction, null);
        var sounds = new java.util.ArrayList<Boolean>();
        executors.put(INCREMENT, (context, configuration, inputs) -> {
            frame.stage(context, () -> {
                sounds.add(ProgramActionSound.muted());
                return ProgramActionTransaction.Undo.NONE;
            });
            return ProgramNodeStep.next("flow");
        });

        assertEquals(ProgramVmResult.Status.SUSPENDED, session.run(100, 10, executors::get, frame).status());
        assertEquals(ProgramVmResult.Status.COMPLETED, session.run(103, 10, executors::get, frame).status());
        assertTrue(transaction.commit().successful());
        assertEquals(List.of(false, true), sounds);
        org.junit.jupiter.api.Assertions.assertFalse(ProgramActionSound.muted());
    }

    @Test
    void missingRequiredInputValueNamesThePortAndTheConsumingNode() {
        var sourceId = AcademyCraft.academy("test/starved_source");
        var consumerId = AcademyCraft.academy("test/starved_consumer");
        var types = nodeTypes();
        types.put(sourceId, type(ProgramNodeRole.ACTION, new ProgramNodeSchema(
                List.of(ProgramPortDefinition.requiredInput("flow", ProgramValueTypes.FLOW)),
                List.of(flowOutput("flow"),
                        ProgramPortDefinition.output("control", ProgramValueTypes.STRUCTURE_CONTROL)))));
        types.put(consumerId, type(ProgramNodeRole.ACTION, new ProgramNodeSchema(
                List.of(ProgramPortDefinition.requiredInput("flow", ProgramValueTypes.FLOW),
                        ProgramPortDefinition.requiredInput("control", ProgramValueTypes.STRUCTURE_CONTROL)),
                List.of(flowOutput("flow")))));
        var graph = new ProgramGraph(
                List.of(node(1, ENTRY), node(2, sourceId), node(3, consumerId)),
                List.of(edge(1, "flow", 2, "flow"),
                        edge(2, "flow", 3, "flow"),
                        edge(2, "control", 3, "control")));
        var compiled = ProgramCompiler.compile(graph,
                new ProgramCompileContext(CATEGORY, Set.of(), ProgramLimits.DEFAULT), types::get);
        assertTrue(compiled.valid(), () -> compiled.diagnostics().toString());
        var executors = executors();
        executors.put(sourceId, (context, configuration, inputs) -> ProgramNodeStep.next("flow"));
        executors.put(consumerId, (context, configuration, inputs) -> ProgramNodeStep.next("flow"));

        var result = new ProgramVm.Session(compiled.program()).run(0, 10, executors::get, null);

        assertEquals(ProgramVmResult.Status.FAILED, result.status());
        assertEquals(3, result.nodeId());
        assertEquals(ProgramVmDiagnostic.MISSING_INPUT_VALUE, result.diagnostic());
        assertEquals("control", result.port());
        assertNull(result.detail());
    }

    @Test
    void actionFailureKeepsTheFailingNodeAndItsDetail() {
        var session = new ProgramVm.Session(compile(new ProgramGraph(
                List.of(node(1, ENTRY), node(2, INCREMENT)),
                List.of(edge(1, "flow", 2, "flow")))));
        var executors = executors();
        executors.put(INCREMENT, (context, configuration, inputs) -> {
            throw new ProgramActionFailure(ProgramVmDiagnostic.ACTION_UNAVAILABLE,
                    "unavailable:foreign_program_control");
        });

        var result = session.run(0, 10, executors::get, null);

        assertEquals(ProgramVmResult.Status.FAILED, result.status());
        assertEquals(2, result.nodeId());
        assertEquals(ProgramVmDiagnostic.ACTION_UNAVAILABLE, result.diagnostic());
        assertEquals("unavailable:foreign_program_control", result.detail());
        assertNull(result.port());
    }

    @Test
    void executesLoopAcrossFuelLimitedTimeSlices() {
        var graph = new ProgramGraph(
                List.of(
                        node(1, ENTRY),
                        node(2, LOOP),
                        node(3, INCREMENT)
                ),
                List.of(
                        edge(1, "flow", 2, "flow"),
                        edge(2, "body", 3, "flow"),
                        edge(3, "flow", 2, "flow")
                )
        );
        var session = new ProgramVm.Session(compile(graph));
        var executors = executors();

        ProgramVmResult result = null;
        for (var tick = 0; tick < 10; tick++) {
            result = session.run(tick, 2, executors::get, null);
            if (result.status() == ProgramVmResult.Status.COMPLETED) break;
            assertEquals(ProgramVmResult.Status.FUEL_EXHAUSTED, result.status());
        }

        assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
        assertEquals(3, session.variables().get("counter").value());
    }

    @Test
    void infiniteControlLoopIsPreemptedByFuel() {
        var graph = new ProgramGraph(
                List.of(node(1, ENTRY), node(2, INCREMENT)),
                List.of(
                        edge(1, "flow", 2, "flow"),
                        edge(2, "flow", 2, "flow")
                )
        );
        var session = new ProgramVm.Session(compile(graph));

        var result = session.run(0, 5, executors()::get, null);

        assertEquals(ProgramVmResult.Status.FUEL_EXHAUSTED, result.status());
        assertEquals(4, session.variables().get("counter").value());
        assertEquals(2, session.currentNodeId());
    }

    @Test
    void explicitYieldResumesOnlyAfterWakeTick() {
        var graph = new ProgramGraph(
                List.of(node(1, ENTRY), node(2, YIELD), node(3, STOP)),
                List.of(
                        edge(1, "flow", 2, "flow"),
                        edge(2, "flow", 3, "flow")
                )
        );
        var session = new ProgramVm.Session(compile(graph));
        var executors = executors();

        var yielded = session.run(100, 10, executors::get, null);
        var early = session.run(102, 10, executors::get, null);
        var resumed = session.run(103, 10, executors::get, null);

        assertEquals(ProgramVmResult.Status.SUSPENDED, yielded.status());
        assertEquals(103, session.wakeAt());
        assertEquals(ProgramVmResult.Status.SUSPENDED, early.status());
        assertEquals(ProgramVmResult.Status.COMPLETED, resumed.status());
        assertTrue((Boolean) session.variables().get("stopped").value());
    }

    @Test
    void terminalYieldStillWaitsBeforeCompleting() {
        var graph = new ProgramGraph(
                List.of(node(1, YIELD)),
                List.of()
        );
        var session = new ProgramVm.Session(compile(graph));
        var executors = executors();

        var yielded = session.run(100, 10, executors::get, null);
        var early = session.run(102, 10, executors::get, null);
        var resumed = session.run(103, 10, executors::get, null);

        assertEquals(ProgramVmResult.Status.SUSPENDED, yielded.status());
        assertEquals(ProgramVmResult.Status.SUSPENDED, early.status());
        assertEquals(ProgramVmResult.Status.COMPLETED, resumed.status());
    }

    @Test
    void executesUniqueOpenActionFlowRootWithoutExplicitEntry() {
        var graph = new ProgramGraph(
                List.of(node(2, INCREMENT)),
                List.of()
        );
        var program = compile(graph);
        var session = new ProgramVm.Session(program);

        var result = session.run(0, 5, executors()::get, null);

        assertEquals(2, program.entryNodeId());
        assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
        assertEquals(1, session.variables().get("counter").value());
    }

    @Test
    void structuredLoopReturnsFromAnUnconnectedBodyAndContinuesAfterAllMembers() {
        var graph = new ProgramGraph(
                List.of(
                        node(1, ENTRY),
                        node(2, CALL_LOOP),
                        node(3, INCREMENT),
                        node(4, STOP)
                ),
                List.of(
                        edge(1, "flow", 2, "flow"),
                        edge(2, "body", 3, "flow"),
                        edge(2, "done", 4, "flow")
                )
        );
        var session = new ProgramVm.Session(compile(graph));

        var result = session.run(0, 20, executors()::get, null);

        assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
        assertEquals(3, session.variables().get("counter").value());
        assertTrue((Boolean) session.variables().get("stopped").value());
    }

    @Test
    void continueLoopReturnsToTheNearestStructuredLoop() {
        var graph = new ProgramGraph(
                List.of(
                        node(1, ENTRY),
                        node(2, CALL_LOOP),
                        node(3, INCREMENT),
                        node(4, CONTINUE_LOOP),
                        node(5, STOP)
                ),
                List.of(
                        edge(1, "flow", 2, "flow"),
                        edge(2, "body", 3, "flow"),
                        edge(3, "flow", 4, "flow"),
                        edge(2, "done", 5, "flow")
                )
        );
        var session = new ProgramVm.Session(compile(graph));

        var result = session.run(0, 30, executors()::get, null);

        assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
        assertEquals(3, session.variables().get("counter").value());
        assertTrue((Boolean) session.variables().get("stopped").value());
    }

    @Test
    void breakLoopJumpsToTheNearestStructuredLoopDoneFlow() {
        var graph = new ProgramGraph(
                List.of(
                        node(1, ENTRY),
                        node(2, CALL_LOOP),
                        node(3, INCREMENT),
                        node(4, BREAK_LOOP),
                        node(5, STOP)
                ),
                List.of(
                        edge(1, "flow", 2, "flow"),
                        edge(2, "body", 3, "flow"),
                        edge(3, "flow", 4, "flow"),
                        edge(2, "done", 5, "flow")
                )
        );
        var session = new ProgramVm.Session(compile(graph));

        var result = session.run(0, 30, executors()::get, null);

        assertEquals(ProgramVmResult.Status.COMPLETED, result.status());
        assertEquals(1, session.variables().get("counter").value());
        assertTrue((Boolean) session.variables().get("stopped").value());
    }

    private static CompiledProgram compile(ProgramGraph graph) {
        var types = nodeTypes();
        var result = ProgramCompiler.compile(
                graph,
                new ProgramCompileContext(CATEGORY, Set.of(), ProgramLimits.DEFAULT),
                types::get
        );
        assertTrue(result.valid(), () -> result.diagnostics().toString());
        return result.program();
    }

    private static Map<ResourceLocation, ProgramNodeType<?>> nodeTypes() {
        var result = new HashMap<ResourceLocation, ProgramNodeType<?>>();
        result.put(ENTRY, type(
                ProgramNodeRole.ENTRY,
                new ProgramNodeSchema(
                        List.of(),
                        List.of(flowOutput("flow"))
                )
        ));
        result.put(LOOP, type(
                ProgramNodeRole.CONTROL,
                new ProgramNodeSchema(
                        List.of(new ProgramPortDefinition("flow", ProgramValueTypes.FLOW, true, 2)),
                        List.of(flowOutput("body"), flowOutput("done"))
                )
        ));
        result.put(CALL_LOOP, type(
                ProgramNodeRole.CONTROL,
                new ProgramNodeSchema(
                        List.of(new ProgramPortDefinition("flow", ProgramValueTypes.FLOW, true, 2)),
                        List.of(flowOutput("body"), flowOutput("done"))
                )
        ));
        result.put(INCREMENT, type(
                ProgramNodeRole.ACTION,
                new ProgramNodeSchema(
                        List.of(new ProgramPortDefinition("flow", ProgramValueTypes.FLOW, true, 2)),
                        List.of(flowOutput("flow"))
                )
        ));
        result.put(CONTINUE_LOOP, type(
                ProgramNodeRole.CONTROL,
                new ProgramNodeSchema(
                        List.of(ProgramPortDefinition.requiredInput(
                                "flow", ProgramValueTypes.FLOW)),
                        List.of()
                )
        ));
        result.put(BREAK_LOOP, type(
                ProgramNodeRole.CONTROL,
                new ProgramNodeSchema(
                        List.of(ProgramPortDefinition.requiredInput(
                                "flow", ProgramValueTypes.FLOW)),
                        List.of()
                )
        ));
        result.put(YIELD, type(
                ProgramNodeRole.SUSPEND,
                new ProgramNodeSchema(
                        List.of(ProgramPortDefinition.requiredInput("flow", ProgramValueTypes.FLOW)),
                        List.of(flowOutput("flow"))
                )
        ));
        result.put(STOP, type(
                ProgramNodeRole.ACTION,
                new ProgramNodeSchema(
                        List.of(ProgramPortDefinition.requiredInput("flow", ProgramValueTypes.FLOW)),
                        List.of()
                )
        ));
        return result;
    }

    private static Map<ResourceLocation, ProgramNodeExecutor<?>> executors() {
        var result = new HashMap<ResourceLocation, ProgramNodeExecutor<?>>();
        result.put(LOOP, (context, unused, unused2) -> {
            var counter = context.variable("counter")
                    .map(value -> (Integer) value.value())
                    .orElse(0);
            return ProgramNodeStep.next(counter < 3 ? "body" : "done");
        });
        result.put(CALL_LOOP, (context, unused, unused2) -> {
            var counter = context.variable("counter")
                    .map(value -> (Integer) value.value())
                    .orElse(0);
            return counter < 3
                    ? ProgramNodeStep.call("body", Map.of())
                    : ProgramNodeStep.next("done");
        });
        result.put(INCREMENT, (context, unused, unused2) -> {
            var counter = context.variable("counter")
                    .map(value -> (Integer) value.value())
                    .orElse(0);
            context.setVariable("counter", new ProgramValue<>(ProgramValueTypes.INTEGER, counter + 1));
            return ProgramNodeStep.next("flow");
        });
        result.put(YIELD, (unused, unused2, unused3) -> ProgramNodeStep.yield("flow", 3));
        result.put(CONTINUE_LOOP, (unused, unused2, unused3) -> ProgramNodeStep.continueLoop());
        result.put(BREAK_LOOP, (unused, unused2, unused3) -> ProgramNodeStep.breakLoop());
        result.put(STOP, (context, unused, unused2) -> {
            context.setVariable("stopped", new ProgramValue<>(ProgramValueTypes.BOOLEAN, true));
            return ProgramNodeStep.stop();
        });
        return result;
    }

    private static ProgramNodeType<Unit> type(ProgramNodeRole role, ProgramNodeSchema schema) {
        return type(MapCodec.unit(Unit.INSTANCE).codec(), role, schema);
    }

    private static <C> ProgramNodeType<C> type(Codec<C> codec, ProgramNodeRole role, ProgramNodeSchema schema) {
        return new ProgramNodeType<>() {
            @Override
            public Codec<C> configurationCodec() {
                return codec;
            }

            @Override
            public int schemaVersion() {
                return 1;
            }

            @Override
            public ProgramNodeSchema schema(C configuration) {
                return schema;
            }

            @Override
            public ProgramNodeRole role() {
                return role;
            }

            @Override
            public ProgramNodePurity purity() {
                return switch (role) {
                    case SUSPEND -> ProgramNodePurity.SUSPEND;
                    case ACTION -> ProgramNodePurity.ACTION;
                    default -> ProgramNodePurity.PURE;
                };
            }

            @Override
            public ProgramNodeScope scope() {
                return ProgramNodeScope.COMMON;
            }
        };
    }

    private static ProgramPortDefinition flowOutput(String name) {
        return new ProgramPortDefinition(name, ProgramValueTypes.FLOW, false, 1);
    }

    private static ProgramGraph.Node node(int id, ResourceLocation type) {
        return new ProgramGraph.Node(id, type, 1, new JsonObject());
    }

    private static ProgramGraph.Edge edge(int from, String output, int to, String input) {
        return new ProgramGraph.Edge(
                new ProgramGraph.Endpoint(from, output),
                new ProgramGraph.Endpoint(to, input)
        );
    }

    private enum Unit {
        INSTANCE
    }
}
