package org.academy.internal.common.ability.program;

import com.google.gson.JsonObject;
import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.program.AbilityProgram;
import org.academy.api.common.ability.program.ProgramEditorLayout;
import org.academy.api.common.ability.program.ProgramGraph;
import org.academy.api.common.ability.program.ProgramValueTypes;
import org.academy.api.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinition;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.BaseAbilityProgramDefinition;
import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.*;

public final class PrecisionPerformanceGraphs {
    private PrecisionPerformanceGraphs() {
    }

    public static AbilityProgram editorGraph(int count) {
        var definition = AbilityProgramDefinitions.require(Identifier.parse("academy:accelerator"));
        if (count == 2) {
            var graph = new ProgramGraph(List.of(
                    node(definition, 0, BaseAbilityProgramDefinition.entryId(definition.category()), null),
                    node(definition, 1, Identifier.parse("academy:program/accelerator/action/wing_sweep"), null)),
                    List.of(edge(0, "flow", 1, "flow")));
            return program(definition, "editor-2", graph, Map.of(0, new ProgramEditorLayout.NodePosition(24, 48),
                    1, new ProgramEditorLayout.NodePosition(320, 48)));
        }
        if (count != 32 && count != 128) throw new IllegalArgumentException("Expected 2, 32 or 128 nodes");
        var nodes = new ArrayList<ProgramGraph.Node>();
        var edges = new ArrayList<ProgramGraph.Edge>();
        var positions = new LinkedHashMap<Integer, ProgramEditorLayout.NodePosition>();
        nodes.add(node(definition, 0, BaseAbilityProgramDefinition.entryId(definition.category()), null));
        var output = new JsonObject();
        output.addProperty("value_type", "float");
        output.addProperty("text", "{value}");
        output.addProperty("audience", "self");
        nodes.add(node(definition, 1, CommonProgramNodeIds.DEBUG_OUTPUT, output));
        var scalar = new JsonObject();
        scalar.addProperty("type", "float");
        scalar.addProperty("value", "1.0");
        nodes.add(node(definition, 2, CommonProgramNodeIds.SCALAR_CONSTANT, scalar));
        var bool = new JsonObject();
        bool.addProperty("type", "boolean");
        bool.addProperty("value", "true");
        nodes.add(node(definition, 3, CommonProgramNodeIds.SCALAR_CONSTANT, bool));
        int previous = 2;
        String previousPort = "value";
        for (int id = 4; id < count; id++) {
            boolean select = id < 10;
            var config = new JsonObject();
            if (select) {
                config.addProperty("type", ProgramValueTypes.FLOAT.id().toString());
                nodes.add(node(definition, id, CommonProgramNodeIds.SELECT_VALUE, config));
                edges.add(edge(3, "value", id, "condition"));
                edges.add(edge(previous, previousPort, id, "when_true"));
                edges.add(edge(2, "value", id, "when_false"));
            } else {
                config.addProperty("type", "float");
                config.addProperty("operator", "add");
                nodes.add(node(definition, id, CommonProgramNodeIds.NUMERIC_ARITHMETIC, config));
                edges.add(edge(previous, previousPort, id, "left"));
                edges.add(edge(2, "value", id, "right"));
            }
            previous = id;
            previousPort = select ? "value" : "result";
        }
        edges.add(edge(0, "flow", 1, "flow"));
        edges.add(edge(previous, previousPort, 1, "value"));
        for (int id = 0; id < count; id++)
            positions.put(id,
                    new ProgramEditorLayout.NodePosition((id % 8) * 116, Math.floorDiv(id, 8) * 105));
        var result = program(definition, "editor-" + count, new ProgramGraph(nodes, edges), positions);
        requireValid(result);
        if (edges.size() != count * 2) throw new IllegalStateException("Dense graph missed its exact edge boundary");
        return result;
    }

    public static Set<Identifier> capabilities(AbilityProgramDefinition definition) {
        var result = new HashSet<Identifier>();
        definition.editorCatalog().entries().forEach(entry -> result.addAll(entry.type().scope().requiredCapabilities()));
        return Set.copyOf(result);
    }

    private static AbilityProgram program(AbilityProgramDefinition definition, String name,
                                          ProgramGraph graph, Map<Integer, ProgramEditorLayout.NodePosition> positions) {
        return new AbilityProgram(AbilityProgram.CURRENT_SCHEMA_VERSION,
                UUID.nameUUIDFromBytes(("precision-performance/" + name).getBytes(StandardCharsets.UTF_8)),
                "Precision C " + name, definition.category(), graph, new ProgramEditorLayout(positions));
    }

    private static ProgramGraph.Node node(AbilityProgramDefinition definition, int id, Identifier type, @Nullable JsonObject config) {
        var entry = Objects.requireNonNull(definition.editorCatalog().entry(type), type.toString());
        var configuration = entry.defaultConfiguration().getAsJsonObject();
        if (config != null)
            config.entrySet().forEach(field -> configuration.add(field.getKey(), field.getValue().deepCopy()));
        return new ProgramGraph.Node(id, type, entry.type().schemaVersion(), configuration);
    }

    private static void requireValid(AbilityProgram program) {
        var definition = AbilityProgramDefinitions.require(program.category());
        var compiled = definition.compile(program, capabilities(definition));
        if (!compiled.valid()) throw new IllegalStateException("Invalid performance graph: " + compiled.diagnostics());
    }

    private static ProgramGraph.Edge edge(int from, String output, int to, String input) {
        return new ProgramGraph.Edge(new ProgramGraph.Endpoint(from, output), new ProgramGraph.Endpoint(to, input));
    }
}
