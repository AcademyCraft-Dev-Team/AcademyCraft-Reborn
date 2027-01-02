package org.academy.internal.common.ability.program;

import com.google.gson.JsonParser;
import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.program.AbilityProgram;
import org.academy.api.common.ability.program.ProgramEditorLayout;
import org.academy.api.common.ability.program.ProgramGraph;
import org.academy.api.common.ability.program.ProgramValueTypes;
import org.academy.api.common.ability.program.registry.CommonProgramNodeIds;

import java.nio.charset.StandardCharsets;
import java.util.*;

final class ProgramAutomaticTestGraphs {
    private static final Identifier CATEGORY = Identifier.parse("academy:accelerator");

    static AbilityProgram program(int slot, int waitTicks) {
        var nodes = new ArrayList<ProgramGraph.Node>();
        var edges = new ArrayList<ProgramGraph.Edge>();
        node(nodes, 1, CommonProgramNodeIds.TRIGGER_LOOP, "{\"enabled\":true,\"interval\":1}");
        node(nodes, 3, CommonProgramNodeIds.SCALAR_CONSTANT, "{\"type\":\"integer\",\"value\":\"1\"}");
        node(nodes, 4, CommonProgramNodeIds.SHARED_VARIABLE_GET, variable("count_" + slot));
        node(nodes, 5, CommonProgramNodeIds.NUMERIC_ARITHMETIC, "{\"type\":\"integer\",\"operator\":\"add\"}");
        node(nodes, 6, CommonProgramNodeIds.SHARED_VARIABLE_SET, variable("count_" + slot));
        node(nodes, 7, CommonProgramNodeIds.CASTER, "{}");
        node(nodes, 8, CommonProgramNodeIds.ENTITY_POSITION, "{}");
        node(nodes, 9, CommonProgramNodeIds.SCALAR_CONSTANT, "{\"type\":\"float\",\"value\":\"16.0\"}");
        node(nodes, 10, CommonProgramNodeIds.ENTITIES_AROUND, "{}");
        node(nodes, 11, CommonProgramNodeIds.collection("entity", "size"), "{}");
        node(nodes, 12, CommonProgramNodeIds.SHARED_VARIABLE_SET, variable("query_" + slot));
        if (waitTicks > 0) {
            node(nodes, 2, CommonProgramNodeIds.WAIT, "{}");
            node(nodes, 13, CommonProgramNodeIds.SCALAR_CONSTANT, "{\"type\":\"integer\",\"value\":\"" + waitTicks + "\"}");
            edge(edges, 1, "flow", 2, "flow");
            edge(edges, 13, "value", 2, "ticks");
            edge(edges, 2, "flow", 6, "flow");
        } else edge(edges, 1, "flow", 6, "flow");
        edge(edges, 4, "value", 5, "left");
        edge(edges, 3, "value", 5, "right");
        edge(edges, 5, "result", 6, "value");
        edge(edges, 6, "flow", 12, "flow");
        edge(edges, 7, "entity", 8, "entity");
        edge(edges, 8, "position", 10, "center");
        edge(edges, 9, "value", 10, "radius");
        edge(edges, 10, "entities", 11, "values");
        edge(edges, 11, "size", 12, "value");
        return new AbilityProgram(AbilityProgram.CURRENT_SCHEMA_VERSION, uuid("graph-" + slot + "-" + waitTicks),
                "Automatic query " + slot, CATEGORY, new ProgramGraph(nodes, edges), ProgramEditorLayout.EMPTY);
    }

    private static String variable(String name) {
        return "{\"name\":\"" + name + "\",\"type\":\"" + ProgramValueTypes.INTEGER.id() + "\"}";
    }

    private static void node(List<ProgramGraph.Node> nodes, int id, Identifier type, String json) {
        nodes.add(new ProgramGraph.Node(id, type, 1, JsonParser.parseString(json)));
    }

    private static void edge(List<ProgramGraph.Edge> edges, int a, String out, int b, String in) {
        edges.add(new ProgramGraph.Edge(new ProgramGraph.Endpoint(a, out), new ProgramGraph.Endpoint(b, in)));
    }

    private static UUID uuid(String label) {
        return UUID.nameUUIDFromBytes(("academy-automatic-" + label).getBytes(StandardCharsets.UTF_8));
    }

    static Map<String, Object> distribution(long[] values) {
        long[] sorted = values.clone();
        Arrays.sort(sorted);
        if (sorted.length == 0 || sorted[0] < 0) return Map.of("available", false, "samples", values.length);
        return Map.of("available", true, "samples", sorted.length, "min", sorted[0], "p50", sorted[(int) Math.ceil(sorted.length * .50) - 1],
                "p95", sorted[(int) Math.ceil(sorted.length * .95) - 1], "p99", sorted[(int) Math.ceil(sorted.length * .99) - 1],
                "max", sorted[sorted.length - 1], "total", Arrays.stream(sorted).sum());
    }

}
