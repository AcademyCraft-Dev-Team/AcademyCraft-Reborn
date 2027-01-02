package org.academy.api.client.render.vfxgraph.nodes;

import org.academy.api.client.render.graph.model.GraphNode;
import org.academy.api.client.render.vfxgraph.sim.SimNode;
import org.academy.api.client.render.vfxgraph.sim.TrailSampler;

final class OutputNodes {
    private OutputNodes() {
    }

    static SimNode noop(GraphNode ignoredNode) {
        return (buf, ctx) -> {
        };
    }

    static SimNode trail(GraphNode node) {
        return new TrailSampler(BlockSim.layerFilter(node.properties()));
    }
}
