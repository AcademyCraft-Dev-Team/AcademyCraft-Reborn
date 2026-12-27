package org.academy.internal.common.ability.program.compile;

import com.mojang.serialization.JsonOps;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.ability.program.compile.CompiledProgram;
import org.academy.api.common.ability.program.compile.ProgramCompileResult;
import org.academy.api.common.ability.program.registry.ProgramNodeLookup;
import org.academy.api.common.profiler.AcademyProfiler;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.stream.Collectors;

public final class ProgramCompiler {
    private ProgramCompiler() {
    }

    public static ProgramCompileResult compile(
            ProgramGraph graph,
            ProgramCompileContext context,
            ProgramNodeLookup lookup
    ) {
        AcademyProfiler.push("academy.program.compile.compiler");
        AcademyProfiler.incrementCounter("program.compile.actual_compilations");
        try {
            var result = compileInternal(graph, context, lookup);
            AcademyProfiler.incrementCounter(result.valid()
                    ? "program.compile.compiler_success" : "program.compile.compiler_rejected");
            return result;
        } finally {
            AcademyProfiler.pop();
        }
    }

    private static ProgramCompileResult compileInternal(
            ProgramGraph graph, ProgramCompileContext context, ProgramNodeLookup lookup
    ) {
        ProgramValidationResult validation;
        AcademyProfiler.push("academy.program.compile.validate");
        try {
            validation = ProgramGraphValidator.validate(graph, context, lookup);
        } finally {
            AcademyProfiler.pop();
        }
        if (!validation.valid()) return new ProgramCompileResult(null, validation.diagnostics());
        if (graph.nodes().isEmpty()) {
            return new ProgramCompileResult(
                    null,
                    List.of(ProgramDiagnostic.graph(ProgramDiagnosticCode.EMPTY_PROGRAM))
            );
        }

        var diagnostics = new ArrayList<ProgramDiagnostic>();
        var nodes = new HashMap<Integer, CompiledProgram.CompiledNode>();
        var entryNodeId = -1;
        AcademyProfiler.push("academy.program.compile.decode_schema");
        try {
            for (var node : graph.nodes()) {
                var type = lookup.find(node.type());
                if (type == null) {
                    diagnostics.add(ProgramDiagnostic.node(ProgramDiagnosticCode.UNKNOWN_NODE_TYPE, node.id()));
                    continue;
                }
                var compiled = compileNode(type, node);
                if (compiled == null) {
                    diagnostics.add(ProgramDiagnostic.node(
                            ProgramDiagnosticCode.INVALID_CONFIGURATION,
                            node.id()
                    ));
                    continue;
                }
                nodes.put(node.id(), compiled);
                if (compiled.role() == ProgramNodeRole.ENTRY) {
                    entryNodeId = node.id();
                }
            }
        } finally {
            AcademyProfiler.pop();
        }
        if (!diagnostics.isEmpty()) return new ProgramCompileResult(null, diagnostics);

        AcademyProfiler.push("academy.program.compile.link");
        try {
            return link(graph, nodes, entryNodeId);
        } finally {
            AcademyProfiler.pop();
        }
    }

    private static ProgramCompileResult link(
            ProgramGraph graph, Map<Integer, CompiledProgram.CompiledNode> nodes, int entryNodeId
    ) {
        var diagnostics = new ArrayList<ProgramDiagnostic>();

        var inputs = new HashMap<CompiledProgram.InputKey, List<CompiledProgram.OutputKey>>();
        var flowTargets = new HashMap<CompiledProgram.FlowKey, ProgramGraph.Endpoint>();
        var dataOutgoing = new HashMap<Integer, List<Integer>>();
        var dataIndegree = new HashMap<Integer, Integer>();
        nodes.keySet().forEach(id -> dataIndegree.put(id, 0));
        for (var edge : graph.edges()) {
            var from = nodes.get(edge.from().nodeId());
            var output = from.schema().output(edge.from().port()).orElseThrow();
            if (output.type().equals(ProgramValueTypes.FLOW)) {
                var key = new CompiledProgram.FlowKey(edge.from().nodeId(), edge.from().port());
                if (flowTargets.putIfAbsent(key, edge.to()) != null) {
                    diagnostics.add(new ProgramDiagnostic(
                            ProgramDiagnosticCode.AMBIGUOUS_FLOW,
                            edge.from().nodeId(),
                            edge.from().port()
                    ));
                }
                continue;
            }
            var input = new CompiledProgram.InputKey(edge.to().nodeId(), edge.to().port());
            inputs.computeIfAbsent(input, unused -> new ArrayList<>()).add(
                    new CompiledProgram.OutputKey(edge.from().nodeId(), edge.from().port())
            );
            dataOutgoing.computeIfAbsent(edge.from().nodeId(), unused -> new ArrayList<>())
                    .add(edge.to().nodeId());
            dataIndegree.computeIfPresent(edge.to().nodeId(), (unused, degree) -> degree + 1);
        }
        if (!diagnostics.isEmpty()) return new ProgramCompileResult(null, diagnostics);

        if (entryNodeId < 0) {
            var incoming = flowTargets.values().stream().map(ProgramGraph.Endpoint::nodeId)
                    .collect(Collectors.toSet());
            var roots = nodes.values().stream()
                    .filter(node -> node.role().requiresFlow())
                    .filter(node -> !incoming.contains(node.id()))
                    .sorted(Comparator.comparingInt(
                            CompiledProgram.CompiledNode::id))
                    .toList();
            if (roots.size() != 1) {
                diagnostics.add(ProgramDiagnostic.graph(ProgramDiagnosticCode.NO_ENTRY));
                return new ProgramCompileResult(null, diagnostics);
            }
            entryNodeId = roots.getFirst().id();
        }

        var pending = new PriorityQueue<Integer>();
        dataIndegree.forEach((id, degree) -> {
            if (degree == 0) pending.add(id);
        });
        var dataOrder = new ArrayList<Integer>(nodes.size());
        while (!pending.isEmpty()) {
            var current = pending.remove();
            dataOrder.add(current);
            for (var target : dataOutgoing.getOrDefault(current, List.of())) {
                var next = dataIndegree.computeIfPresent(target, (unused, degree) -> degree - 1);
                if (next != null && next == 0) pending.add(target);
            }
        }
        return new ProgramCompileResult(
                new CompiledProgram(graph, entryNodeId, nodes, dataOrder, inputs, flowTargets),
                List.of()
        );
    }

    private static <C> CompiledProgram.@Nullable CompiledNode compileNode(
            ProgramNodeType<C> type,
            ProgramGraph.Node node
    ) {
        AcademyProfiler.incrementCounter("program.compile.node_decode_attempts");
        try {
            var configuration = type.configurationCodec()
                    .parse(JsonOps.INSTANCE, node.configuration())
                    .result()
                    .orElse(null);
            if (configuration == null) return null;
            var schema = type.resolvedSchema(configuration);
            return new CompiledProgram.CompiledNode(
                    node.id(),
                    node.type(),
                    type,
                    configuration,
                    type.role(),
                    schema
            );
        } catch (RuntimeException exception) {
            return null;
        }
    }
}
