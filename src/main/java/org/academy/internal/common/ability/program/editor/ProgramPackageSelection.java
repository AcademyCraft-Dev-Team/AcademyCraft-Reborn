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
        var selected = new ArrayList<ProgramGraph.Node>();
        boolean requiresFlow = false;
        for (var node : original.graph().nodes()) {
            if (!selection.contains(node.id())) continue;
            var entry = catalog.entry(node.type());
            if (entry == null) continue;
            var role = entry.type().role();
            if (role == ProgramNodeRole.ENTRY) continue;
            selected.add(node);
            requiresFlow |= role.requiresFlow();
        }
        selected.sort(Comparator.comparingInt(ProgramGraph.Node::id));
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
        }

        var internalInputs = internal.stream().map(ProgramGraph.Edge::to).collect(Collectors.toSet());
        var internalOutputs = internal.stream().map(ProgramGraph.Edge::from).collect(Collectors.toSet());
        var inputs = new ArrayList<ProgramPackage.Port>();
        var unwiredInputs = new LinkedHashMap<ProgramGraph.Endpoint, ProgramPackage.Port>();
        var wiredInputs = new HashMap<ProgramGraph.Edge, ProgramPackage.Port>();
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
                if (port.type().equals(ProgramValueTypes.FLOW)) {
                    if (!internalInputs.contains(endpoint) || incoming.containsKey(endpoint)) roots.add(endpoint);
                    continue;
                }
                var sources = incoming.get(endpoint);
                if (sources == null) {
                    if (!internalInputs.contains(endpoint)) {
                        var input = new ProgramPackage.Port("input_" + (inputs.size() + 1), port.type(), port.required());
                        inputs.add(input);
                        unwiredInputs.put(endpoint, input);
                    }
                } else {
                    for (var source : sources) {
                        var input = new ProgramPackage.Port("input_" + (inputs.size() + 1), port.type(), true);
                        inputs.add(input);
                        wiredInputs.put(new ProgramGraph.Edge(source, endpoint), input);
                    }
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
        if (!usesFlow && requiresFlow) {
            throw new IllegalArgumentException("Package flow must have an entry");
        }

        var namedEntries = roots.size() > 1;
        var namedExits = exits.size() > 1;
        var signature = new ProgramPackageNodes.Signature(
                signaturePorts(inputs, "entry", namedEntries ? roots.size() : 0),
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
        var bodyEdges = new ArrayList<ProgramGraph.Edge>();
        unwiredInputs.forEach((endpoint, port) -> bodyEdges.add(edge(argsId, port.name(), endpoint)));
        outputs.forEach((endpoint, port) ->
                bodyEdges.add(new ProgramGraph.Edge(endpoint, new ProgramGraph.Endpoint(returnId, port.name()))));
        var inlets = new HashMap<ProgramGraph.Endpoint, String>();
        var outlets = new HashMap<ProgramGraph.Endpoint, String>();
        if (usesFlow) {
            if (namedEntries) {
                bodyNodes.add(new ProgramGraph.Node(routeId, ProgramPackageNodes.ROUTE, 1, schemaConfig));
                bodyEdges.add(edge(entryId, "flow", new ProgramGraph.Endpoint(routeId, "flow")));
            }
            for (int i = 0; i < roots.size(); i++) {
                var root = roots.get(i);
                var portName = namedEntries ? flowName("entry", i) : "flow";
                inlets.put(root, portName);
                bodyEdges.add(edge(namedEntries ? routeId : entryId, portName, root));
            }
            for (int i = 0; i < exits.size(); i++) {
                var exit = exits.get(i);
                var portName = namedExits ? flowName("exit", i) : "flow";
                outlets.put(exit, portName);
                bodyEdges.add(new ProgramGraph.Edge(exit, new ProgramGraph.Endpoint(returnId, portName)));
            }
        } else {
            bodyEdges.add(edge(entryId, "flow", new ProgramGraph.Endpoint(returnId, "flow")));
        }
        // Replay edges in authored order so variadic inputs on either side keep their sequence.
        for (var originalEdge : allEdges) {
            var from = originalEdge.from();
            var to = originalEdge.to();
            if (ids.contains(from.nodeId()) && ids.contains(to.nodeId())) {
                bodyEdges.add(originalEdge);
            } else if (ids.contains(to.nodeId())) {
                var input = wiredInputs.get(originalEdge);
                if (input != null) bodyEdges.add(edge(argsId, input.name(), to));
                var portName = input == null ? inlets.get(to) : input.name();
                exterior.add(new ProgramGraph.Edge(from, new ProgramGraph.Endpoint(callId, portName)));
            } else if (ids.contains(from.nodeId())) {
                var output = outputs.get(from);
                exterior.add(edge(callId, output == null ? outlets.get(from) : output.name(), to));
            } else {
                exterior.add(originalEdge);
            }
        }

        var bodyLayout = new HashMap<Integer, ProgramEditorLayout.NodePosition>();
        var outerLayout = new HashMap<>(original.editorLayout().nodePositions());
        for (var id : ids) {
            var position = outerLayout.remove(id);
            if (position != null) bodyLayout.put(id, position);
        }
        if (bodyLayout.containsKey(callId)) outerLayout.put(callId, bodyLayout.get(callId));
        var body = new AbilityProgram(original.schemaVersion(), UUID.randomUUID(), name, original.category(),
                new ProgramGraph(bodyNodes, bodyEdges), new ProgramEditorLayout(bodyLayout));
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
