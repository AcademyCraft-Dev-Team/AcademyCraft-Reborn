package org.academy.internal.common.ability.program.editor;

import org.academy.api.common.ability.program.*;
import org.academy.internal.common.ability.program.ProgramPackageNodes;

import java.util.*;
import java.util.stream.Collectors;

/** Extracts a selection and wires a call to the extracted graph's boundary. */
public final class ProgramPackageSelection {
    private ProgramPackageSelection() {
    }

    public static Result pack(ProgramEditorDocument document, Set<Integer> selection, String name) {
        var original = document.program();
        var catalog = document.catalog();
        var selected = original.graph().nodes().stream()
                .filter(node -> selection.contains(node.id()))
                .filter(node -> catalog.entry(node.type()) != null
                        && catalog.entry(node.type()).type().role() != ProgramNodeRole.ENTRY)
                .sorted(Comparator.comparingInt(ProgramGraph.Node::id)).toList();
        if (selected.isEmpty()) throw new IllegalArgumentException("Package selection is empty");
        var ids = selected.stream().map(ProgramGraph.Node::id).collect(Collectors.toUnmodifiableSet());
        var allEdges = original.graph().edges();
        var internal = new ArrayList<ProgramGraph.Edge>();
        var exterior = new ArrayList<ProgramGraph.Edge>();
        var incoming = new HashMap<ProgramGraph.Endpoint, List<ProgramGraph.Endpoint>>();
        var outgoing = new HashMap<ProgramGraph.Endpoint, List<ProgramGraph.Endpoint>>();
        for (var edge : allEdges) {
            var source = ids.contains(edge.from().nodeId());
            var destination = ids.contains(edge.to().nodeId());
            if (source && destination) internal.add(edge);
            else if (source) outgoing.computeIfAbsent(edge.from(), ignored -> new ArrayList<>()).add(edge.to());
            else if (destination) incoming.computeIfAbsent(edge.to(), ignored -> new ArrayList<>()).add(edge.from());
            else exterior.add(edge);
        }

        var internalInputs = internal.stream().map(ProgramGraph.Edge::to).collect(Collectors.toSet());
        var internalOutputs = internal.stream().map(ProgramGraph.Edge::from).collect(Collectors.toSet());
        var inputs = new LinkedHashMap<ProgramGraph.Endpoint, ProgramPackage.Port>();
        var outputs = new LinkedHashMap<ProgramGraph.Endpoint, ProgramPackage.Port>();
        var roots = new ArrayList<ProgramGraph.Endpoint>();
        var exits = new ArrayList<ProgramGraph.Endpoint>();
        for (var node : selected) {
            var schema = catalog.schema(node.type(), node.configuration());
            if (schema == null || ProgramPackageNodes.isBoundary(node.type())) {
                throw new IllegalArgumentException("Invalid node in package selection");
            }
            for (var port : schema.inputs()) {
                var endpoint = new ProgramGraph.Endpoint(node.id(), port.name());
                if (internalInputs.contains(endpoint)) {
                    if (incoming.containsKey(endpoint)) throw new IllegalArgumentException("Mixed package input wiring");
                    continue;
                }
                if (port.type().equals(ProgramValueTypes.FLOW)) roots.add(endpoint);
                else {
                    if (incoming.getOrDefault(endpoint, List.of()).size() > 1) {
                        throw new IllegalArgumentException("Package data input has multiple external sources");
                    }
                    inputs.put(endpoint, new ProgramPackage.Port("input_" + (inputs.size() + 1), port.type(),
                            port.required() || incoming.containsKey(endpoint)));
                }
            }
            for (var port : schema.outputs()) {
                var endpoint = new ProgramGraph.Endpoint(node.id(), port.name());
                if (internalOutputs.contains(endpoint) && !outgoing.containsKey(endpoint)) continue;
                if (port.type().equals(ProgramValueTypes.FLOW)) {
                    if (!port.name().equals("body") || outgoing.containsKey(endpoint)) exits.add(endpoint);
                } else outputs.put(endpoint, new ProgramPackage.Port("output_" + (outputs.size() + 1), port.type(), false));
            }
        }
        var usesFlow = !roots.isEmpty();
        if (!usesFlow && selected.stream().anyMatch(node -> catalog.entry(node.type()).type().role().requiresFlow())) {
            throw new IllegalArgumentException("Package flow must have an entry");
        }

        var namedEntries = roots.size() > 1;
        var namedExits = exits.size() > 1;
        var signature = new ProgramPackageNodes.Signature(
                signaturePorts(inputs.values(), "entry", namedEntries ? roots.size() : 0),
                signaturePorts(outputs.values(), "exit", namedExits ? exits.size() : 0));
        var schemaConfig = ProgramPackageNodes.signatureConfig(signature);
        var maxId = selected.getLast().id();
        if (maxId > 1_000_000 - (namedEntries ? 4 : 3)) {
            throw new IllegalArgumentException("No available package boundary node IDs");
        }
        var entryId = maxId + 1;
        var argsId = maxId + 2;
        var returnId = maxId + 3;
        var routeId = maxId + 4;
        var manual = catalog.entries().stream().filter(entry -> entry.type().role() == ProgramNodeRole.ENTRY
                && entry.id().getPath().endsWith("/on_cast")).findFirst().orElseThrow();
        var bodyNodes = new ArrayList<>(selected);
        bodyNodes.add(new ProgramGraph.Node(entryId, manual.id(), manual.type().schemaVersion(), manual.defaultConfiguration()));
        bodyNodes.add(new ProgramGraph.Node(argsId, ProgramPackageNodes.ARGUMENTS, 1, schemaConfig));
        bodyNodes.add(new ProgramGraph.Node(returnId, ProgramPackageNodes.RETURN, 1, schemaConfig));
        var callId = selected.getFirst().id();
        inputs.forEach((endpoint, port) -> {
            internal.add(edge(argsId, port.name(), endpoint));
            for (var source : incoming.getOrDefault(endpoint, List.of())) {
                exterior.add(new ProgramGraph.Edge(source, new ProgramGraph.Endpoint(callId, port.name())));
            }
        });
        outputs.forEach((endpoint, port) -> {
            internal.add(new ProgramGraph.Edge(endpoint, new ProgramGraph.Endpoint(returnId, port.name())));
            for (var destination : outgoing.getOrDefault(endpoint, List.of())) {
                exterior.add(edge(callId, port.name(), destination));
            }
        });
        if (usesFlow) {
            if (namedEntries) {
                bodyNodes.add(new ProgramGraph.Node(routeId, ProgramPackageNodes.ROUTE, 1, schemaConfig));
                internal.add(edge(entryId, "flow", new ProgramGraph.Endpoint(routeId, "flow")));
            }
            for (int i = 0; i < roots.size(); i++) {
                var root = roots.get(i);
                var portName = namedEntries ? flowName("entry", i) : "flow";
                internal.add(edge(namedEntries ? routeId : entryId, portName, root));
                for (var source : incoming.getOrDefault(root, List.of())) {
                    exterior.add(new ProgramGraph.Edge(source, new ProgramGraph.Endpoint(callId, portName)));
                }
            }
            for (int i = 0; i < exits.size(); i++) {
                var exit = exits.get(i);
                var portName = namedExits ? flowName("exit", i) : "flow";
                internal.add(new ProgramGraph.Edge(exit, new ProgramGraph.Endpoint(returnId, portName)));
                for (var destination : outgoing.getOrDefault(exit, List.of())) {
                    exterior.add(edge(callId, portName, destination));
                }
            }
        } else {
            internal.add(edge(entryId, "flow", new ProgramGraph.Endpoint(returnId, "flow")));
        }

        var bodyLayout = new HashMap<Integer, ProgramEditorLayout.NodePosition>();
        var outerLayout = new HashMap<>(original.editorLayout().nodePositions());
        for (var id : ids) {
            var position = outerLayout.remove(id);
            if (position != null) bodyLayout.put(id, position);
        }
        if (bodyLayout.containsKey(callId)) outerLayout.put(callId, bodyLayout.get(callId));
        var body = new AbilityProgram(original.schemaVersion(), UUID.randomUUID(), name, original.category(),
                new ProgramGraph(bodyNodes, internal), new ProgramEditorLayout(bodyLayout));
        var item = new ProgramPackage(name, body, signature.inputs(), signature.outputs());
        var outerNodes = new ArrayList<>(original.graph().nodes().stream().filter(node -> !ids.contains(node.id())).toList());
        outerNodes.add(new ProgramGraph.Node(callId, usesFlow ? ProgramPackageNodes.CALL : ProgramPackageNodes.QUERY,
                1, ProgramPackageNodes.callConfig(new ProgramPackageNodes.Call(name, signature))));
        var replacement = new AbilityProgram(original.schemaVersion(), original.id(), original.name(), original.category(),
                new ProgramGraph(outerNodes, exterior), new ProgramEditorLayout(outerLayout));
        if (!document.validationOf(body).valid() || !document.validationOf(replacement).valid()) {
            throw new IllegalArgumentException("Package selection produces an invalid graph");
        }
        return new Result(replacement, item, callId);
    }

    private static List<ProgramPackage.Port> signaturePorts(
            Collection<ProgramPackage.Port> values, String prefix, int flows
    ) {
        var ports = new ArrayList<>(values);
        for (int i = 0; i < flows; i++) {
            ports.add(new ProgramPackage.Port(flowName(prefix, i), ProgramValueTypes.FLOW, false));
        }
        return ports;
    }

    private static String flowName(String prefix, int index) {
        return prefix + "_" + (index + 1);
    }

    private static ProgramGraph.Edge edge(int from, String port, ProgramGraph.Endpoint to) {
        return new ProgramGraph.Edge(new ProgramGraph.Endpoint(from, port), to);
    }

    public record Result(AbilityProgram replacement, ProgramPackage item, int callNodeId) {
    }
}
