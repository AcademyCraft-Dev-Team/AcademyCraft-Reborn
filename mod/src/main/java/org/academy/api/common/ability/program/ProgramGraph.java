package org.academy.api.common.ability.program;

import com.google.gson.JsonElement;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Objects;

public record ProgramGraph(List<Node> nodes, List<Edge> edges) {
    public static final ProgramGraph EMPTY = new ProgramGraph(List.of(), List.of());

    public ProgramGraph {
        nodes = List.copyOf(nodes);
        edges = ProgramCategoryHooks.canonicalInputs(nodes, List.copyOf(edges));
    }

    public record Node(
            int id,
            ResourceLocation type,
            int schemaVersion,
            JsonElement configuration
    ) {
        public Node {
            Objects.requireNonNull(type, "type");
            configuration = configuration.deepCopy();
        }

        @Override
        public JsonElement configuration() {
            return configuration.deepCopy();
        }
    }

    public record Endpoint(int nodeId, String port) {
        public Endpoint {
            Objects.requireNonNull(port, "port");
            if (port.isBlank()) throw new IllegalArgumentException("Program endpoint port cannot be blank");
        }
    }

    public record Edge(Endpoint from, Endpoint to) {
        public Edge {
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(to, "to");
        }
    }
}
