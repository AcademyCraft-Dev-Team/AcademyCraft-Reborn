package org.academy.internal.common.ability.program;

import com.google.gson.JsonParser;
import org.academy.api.common.ability.program.AbilityProgram;
import org.academy.api.common.ability.program.ProgramBook;
import org.academy.api.common.ability.program.ProgramGraph;
import org.academy.api.common.ability.program.compile.ProgramBookCodec;
import org.academy.api.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.api.common.profiler.AcademyProfiler;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramNodeCatalog;
import org.academy.internal.common.ability.program.migrate.ProgramGraphMigrations;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.junit.jupiter.api.Test;

import java.lang.management.ThreadMXBean;
import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ProgramAutomaticMetricsTest {
    @Test
    void nestedDifferentOwnerAndUnavailableClocksPreserveOuterCountersAndBodyException() throws Exception {
        var property = System.getProperty("academy.precisionAutomaticBenchmark");
        System.setProperty("academy.precisionAutomaticBenchmark", "true");
        var outer = UUID.randomUUID();
        var inner = UUID.randomUUID();
        var cpuField = ProgramAutomaticMetrics.class.getDeclaredField("cpu");
        var allocationField = ProgramAutomaticMetrics.class.getDeclaredField("allocation");
        cpuField.setAccessible(true);
        allocationField.setAccessible(true);
        Object originalCpu = null, originalAllocation = null;
        try {
            ProgramAutomaticMetrics.start(Set.of(outer, inner));
            originalCpu = cpuField.get(null);
            originalAllocation = allocationField.get(null);
            cpuField.set(null, Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{ThreadMXBean.class}, (_, _, _) -> {
                        throw new SecurityException("unavailable clock");
                    }));
            allocationField.set(null, Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{com.sun.management.ThreadMXBean.class}, (_, _, _) -> {
                        throw new UnsupportedOperationException("unavailable allocation");
                    }));
            var expected = new IllegalStateException("business failure");
            try (var ignored = ProgramAutomaticMetrics.dispatch(outer, ProgramTriggers.Type.LOOP)) {
                var actual = assertThrows(IllegalStateException.class, () -> {
                    try (var _ = ProgramAutomaticMetrics.dispatch(inner, ProgramTriggers.Type.HEALTH)) {
                        throw expected;
                    }
                });
                assertSame(expected, actual);
                ProgramAutomaticMetrics.count(ProgramAutomaticMetrics.Counter.ACCEPTED_IMMEDIATE);
                try (var _ = ProgramAutomaticMetrics.dispatch(UUID.randomUUID(), ProgramTriggers.Type.LOOP)) {
                    ProgramAutomaticMetrics.count(ProgramAutomaticMetrics.Counter.LOCKED);
                }
                ProgramAutomaticMetrics.count(ProgramAutomaticMetrics.Counter.ACCEPTED_IMMEDIATE);
            }
            var snapshot = ProgramAutomaticMetrics.snapshotAndReset();
            var counts = (Map<?, ?>) snapshot.get("counters");
            assertEquals(2L, counts.get("dispatch"));
            assertEquals(2L, counts.get("accepted_immediate"));
            assertEquals(0L, counts.get("locked"));
            var total = (Map<?, ?>) ((Map<?, ?>) snapshot.get("stages")).get("total");
            assertEquals(2L, total.get("calls"));
            assertEquals(-1L, total.get("cpu_ns"));
            assertEquals(-1L, total.get("allocated_bytes"));
        } finally {
            cpuField.set(null, originalCpu);
            allocationField.set(null, originalAllocation);
            ProgramAutomaticMetrics.stop();
            if (property == null) System.clearProperty("academy.precisionAutomaticBenchmark");
            else System.setProperty("academy.precisionAutomaticBenchmark", property);
        }
    }

    @Test
    void observationsIncludeOwnedEarlyExitAndExceptionScopesButExcludeOtherOwners() {
        var previous = System.getProperty("academy.precisionAutomaticBenchmark");
        System.setProperty("academy.precisionAutomaticBenchmark", "true");
        var owner = UUID.randomUUID();
        try {
            ProgramAutomaticMetrics.start(Set.of(owner));
            try (var ignored = ProgramAutomaticMetrics.dispatch(UUID.randomUUID(), ProgramTriggers.Type.LOOP)) {
                ProgramAutomaticMetrics.count(ProgramAutomaticMetrics.Counter.LOCKED);
            }
            assertThrows(IllegalStateException.class, () -> {
                try (var ignored = ProgramAutomaticMetrics.dispatch(owner, ProgramTriggers.Type.HEALTH);
                     var _ = ProgramAutomaticMetrics.stage(ProgramAutomaticMetrics.Stage.BOOK)) {
                    ProgramAutomaticMetrics.count(ProgramAutomaticMetrics.Counter.LOCKED);
                    throw new IllegalStateException("fixture failure");
                }
            });
            var snapshot = ProgramAutomaticMetrics.snapshotAndReset();
            var counters = (Map<?, ?>) snapshot.get("counters");
            assertEquals(1L, counters.get("dispatch"));
            assertEquals(1L, counters.get("health_dispatch"));
            assertEquals(0L, counters.get("loop_dispatch"));
            assertEquals(1L, counters.get("locked"));
            var stages = (Map<?, ?>) snapshot.get("stages");
            assertEquals(1L, ((Map<?, ?>) stages.get("book")).get("calls"));
            assertEquals(1L, ((Map<?, ?>) stages.get("total")).get("calls"));
            assertTrue(((Number) ((Map<?, ?>) stages.get("total")).get("wall_ns")).longValue() >= 0);
            assertEquals(0L, ((Map<?, ?>) ProgramAutomaticMetrics.snapshotAndReset().get("counters")).get("dispatch"));
            assertFalse(AcademyProfiler.isCapturingZones());
        } finally {
            ProgramAutomaticMetrics.stop();
            if (previous == null) System.clearProperty("academy.precisionAutomaticBenchmark");
            else System.setProperty("academy.precisionAutomaticBenchmark", previous);
        }
    }

    @Test
    void benchmarkUsesValidOrdinaryQueryAndResumableGraphsAndRoundTripsTheirBook() {
        var definition = AbilityProgramDefinitions.require(AcceleratorProgramNodeCatalog.ACCELERATOR);
        for (int wait : new int[]{0, 4, 72000}) {
            var graph = ProgramAutomaticTestGraphs.program(0, wait);
            var compiled = definition.compile(graph, Set.of());
            assertTrue(compiled.valid(), compiled.diagnostics().toString());
            var book = ProgramBook.empty(10).replaceSlot(0, graph);
            var decoded = ProgramBookCodec.decode(ProgramBookCodec.encode(book));
            assertTrue(decoded.valid());
            var restored = decoded.book();
            assertNotNull(restored);
            var program = restored.slot(0).program();
            assertNotNull(program);
            assertEquals(graph.graph(), program.graph());
        }
    }

    @Test
    void legacyScalarAndArithmeticAliasesRemainASeparateCompatibleControl() {
        var modern = ProgramAutomaticTestGraphs.program(0, 4);
        var nodes = modern.graph().nodes().stream().map(node -> switch (node.id()) {
            case 3, 13 -> new ProgramGraph.Node(node.id(),
                    CommonProgramNodeIds.INTEGER_CONSTANT,
                    1, JsonParser.parseString("{\"value\":" + (node.id() == 3 ? 1 : 4) + "}"));
            case 5 -> new ProgramGraph.Node(node.id(),
                    CommonProgramNodeIds.INTEGER_ADD, 1,
                    JsonParser.parseString("{}"));
            case 9 -> new ProgramGraph.Node(node.id(),
                    CommonProgramNodeIds.FLOAT_CONSTANT, 1,
                    JsonParser.parseString("{\"value\":16.0}"));
            default -> node;
        }).toList();
        var legacy = new AbilityProgram(modern.schemaVersion(), modern.id(), modern.name(), modern.category(),
                new ProgramGraph(nodes, modern.graph().edges()), modern.editorLayout());
        var definition = AbilityProgramDefinitions.require(modern.category());
        var migrated = ProgramGraphMigrations.migrate(legacy, definition.nodeLookup());
        assertFalse(migrated.changed(), "Accelerator EMPTY migrator preserves supported scalar aliases");
        assertEquals(legacy.graph(), migrated.program().graph());
        assertTrue(definition.compile(legacy, Set.of()).valid());
        assertTrue(definition.compile(modern, Set.of()).valid());
    }

    @Test
    void percentileDefinitionPreservesSampleCountAndUnsupportedCounterState() {
        var result = ProgramAutomaticTestGraphs.distribution(new long[]{4, 1, 3, 2});
        assertEquals(4, result.get("samples"));
        assertEquals(2L, result.get("p50"));
        assertEquals(4L, result.get("p95"));
        assertEquals(4L, result.get("p99"));
        assertEquals(false, ProgramAutomaticTestGraphs.distribution(new long[]{-1, -1}).get("available"));
    }
}
