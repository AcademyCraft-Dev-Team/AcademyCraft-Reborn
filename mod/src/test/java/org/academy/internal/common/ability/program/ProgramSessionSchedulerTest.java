package org.academy.internal.common.ability.program;

import org.academy.api.common.ability.program.compile.CompiledProgram;
import org.academy.internal.common.ability.program.compile.ProgramCompiler;
import org.academy.internal.common.ability.program.registry.ProgramExecutorLookup;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;
import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import net.minecraft.resources.ResourceLocation;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.*;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ProgramSessionSchedulerTest {
    private static final ResourceLocation CATEGORY = AcademyCraft.academy("precision");
    private static final ResourceLocation ENTRY = AcademyCraft.academy("test/scheduler_entry");
    private static final ResourceLocation YIELD = AcademyCraft.academy("test/scheduler_yield");
    private static final ResourceLocation LOOP = AcademyCraft.academy("test/scheduler_loop");
    private static final ResourceLocation STOP = AcademyCraft.academy("test/scheduler_stop");

    @Test
    void resumesYieldedProgramAndReportsCompletion() {
        var scheduler = new ProgramSessionScheduler<String>();
        var terminations = new ArrayList<ProgramSessionScheduler.Termination>();
        assertTrue(scheduler.start(
                "session",
                compile(List.of(YIELD, STOP)),
                executors()::get,
                null,
                8,
                0,
                10,
                (unused, termination) -> terminations.add(termination)
        ));

        scheduler.tick(0);
        scheduler.tick(2);
        assertEquals(1, scheduler.size());
        scheduler.tick(3);

        assertEquals(0, scheduler.size());
        assertEquals(1, terminations.size());
        assertEquals(
                ProgramSessionScheduler.TerminationKind.COMPLETED,
                terminations.getFirst().kind()
        );
    }

    @Test
    void resumesAnAlreadyStartedVmWithoutResettingItsWakeTick() {
        var program = compile(List.of(YIELD, STOP));
        var session = new ProgramVm.Session(program);
        assertEquals(
                ProgramVmResult.Status.SUSPENDED,
                session.run(100, 8, executors()::get, null).status()
        );
        assertEquals(103L, session.wakeAt());

        var scheduler = new ProgramSessionScheduler<String>();
        var terminations = new ArrayList<ProgramSessionScheduler.Termination>();
        assertTrue(scheduler.start(
                "session",
                session,
                executors()::get,
                null,
                8,
                101,
                10,
                (unused, termination) -> terminations.add(termination)
        ));

        scheduler.tick(101);
        scheduler.tick(102);
        assertTrue(scheduler.contains("session"));
        scheduler.tick(103);
        assertFalse(scheduler.contains("session"));
        assertEquals(
                ProgramSessionScheduler.TerminationKind.COMPLETED,
                terminations.getFirst().kind()
        );
    }

    @Test
    void expiresFuelBoundInfiniteProgramAndRejectsDuplicateKey() {
        var scheduler = new ProgramSessionScheduler<String>();
        var terminations = new ArrayList<ProgramSessionScheduler.Termination>();
        var program = compile(List.of(LOOP));
        assertTrue(scheduler.start(
                "session",
                program,
                executors()::get,
                null,
                2,
                10,
                2,
                (unused, termination) -> terminations.add(termination)
        ));
        assertFalse(scheduler.start(
                "session",
                program,
                executors()::get,
                null,
                2,
                10,
                2,
                (unused, unused2) -> {
                }
        ));

        scheduler.tick(10);
        scheduler.tick(11);
        scheduler.tick(12);

        assertEquals(0, scheduler.size());
        assertEquals(
                ProgramSessionScheduler.TerminationKind.EXPIRED,
                terminations.getFirst().kind()
        );
    }

    @Test
    void cancelledSessionFromAnotherCallbackDoesNotRunFromTickSnapshot() {
        var scheduler = new ProgramSessionScheduler<String>();
        var executions = new AtomicInteger();
        var program = compile(List.of(STOP));
        ProgramExecutorLookup executors = type -> type.equals(STOP)
                ? (unused, unused2, unused3) -> {
            executions.incrementAndGet();
            return ProgramNodeStep.stop();
        }
                : null;
        assertTrue(scheduler.start(
                "first", program, executors, null, 4, 0, 10,
                (unused, unused2) -> scheduler.cancel("second")
        ));
        assertTrue(scheduler.start(
                "second", program, executors, null, 4, 0, 10, (unused, unused2) -> {
                }
        ));

        scheduler.tick(0);

        assertEquals(1, executions.get());
        assertEquals(0, scheduler.size());
    }

    @Test
    void targetedTickAdvancesOnlyTheSelectedSession() {
        var scheduler = new ProgramSessionScheduler<String>();
        var program = compile(List.of(STOP));
        assertTrue(scheduler.start(
                "first", program, executors()::get, null, 4, 0, 10, (unused, unused2) -> {
                }
        ));
        assertTrue(scheduler.start(
                "second", program, executors()::get, null, 4, 0, 10, (unused, unused2) -> {
                }
        ));

        scheduler.tick("first", 0);

        assertFalse(scheduler.contains("first"));
        assertTrue(scheduler.contains("second"));
        scheduler.tick("second", 0);
        assertEquals(0, scheduler.size());
    }

    private static CompiledProgram compile(List<ResourceLocation> flowNodes) {
        var nodes = new ArrayList<ProgramGraph.Node>();
        var edges = new ArrayList<ProgramGraph.Edge>();
        nodes.add(node(0, ENTRY));
        for (var index = 0; index < flowNodes.size(); index++) {
            var id = index + 1;
            nodes.add(node(id, flowNodes.get(index)));
            edges.add(edge(id - 1, "flow", id, "flow"));
        }
        if (flowNodes.size() == 1 && flowNodes.getFirst().equals(LOOP)) {
            edges.add(edge(1, "flow", 1, "flow"));
        }
        var types = Map.<ResourceLocation, ProgramNodeType<?>>of(
                ENTRY, type(ProgramNodeRole.ENTRY, false),
                YIELD, type(ProgramNodeRole.SUSPEND, true),
                LOOP, type(ProgramNodeRole.ACTION, true),
                STOP, type(ProgramNodeRole.ACTION, false)
        );
        var result = ProgramCompiler.compile(
                new ProgramGraph(nodes, edges),
                new ProgramCompileContext(CATEGORY, Set.of(), ProgramLimits.DEFAULT),
                types::get
        );
        assertTrue(result.valid(), () -> result.diagnostics().toString());
        return result.program();
    }

    private static Map<ResourceLocation, ProgramNodeExecutor<?>> executors() {
        return Map.of(
                YIELD, (unused, unused2, unused3) -> ProgramNodeStep.yield("flow", 3),
                LOOP, (unused, unused2, unused3) -> ProgramNodeStep.next("flow"),
                STOP, (unused, unused2, unused3) -> ProgramNodeStep.stop()
        );
    }

    private static ProgramNodeType<Unit> type(ProgramNodeRole role, boolean hasFlowOutput) {
        return new ProgramNodeType<>() {
            @Override
            public Codec<Unit> configurationCodec() {
                return MapCodec.unit(Unit.INSTANCE).codec();
            }

            @Override
            public int schemaVersion() {
                return 1;
            }

            @Override
            public ProgramNodeSchema schema(Unit configuration) {
                return new ProgramNodeSchema(
                        role == ProgramNodeRole.ENTRY
                                ? List.of()
                                : List.of(role == ProgramNodeRole.ACTION && hasFlowOutput
                                ? new ProgramPortDefinition(
                                "flow", ProgramValueTypes.FLOW, true, 2)
                                : ProgramPortDefinition.requiredInput(
                                "flow", ProgramValueTypes.FLOW)),
                        hasFlowOutput || role == ProgramNodeRole.ENTRY
                                ? List.of(ProgramPortDefinition.output(
                                "flow", ProgramValueTypes.FLOW))
                                : List.of()
                );
            }

            @Override
            public ProgramNodeRole role() {
                return role;
            }

            @Override
            public ProgramNodePurity purity() {
                return role == ProgramNodeRole.SUSPEND
                        ? ProgramNodePurity.SUSPEND
                        : ProgramNodePurity.ACTION;
            }

            @Override
            public ProgramNodeScope scope() {
                return ProgramNodeScope.COMMON;
            }
        };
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
