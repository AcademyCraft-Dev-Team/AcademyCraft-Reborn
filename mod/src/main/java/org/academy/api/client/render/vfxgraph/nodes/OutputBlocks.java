package org.academy.api.client.render.vfxgraph.nodes;

import org.academy.api.client.render.vfxgraph.model.VfxBlock;
import org.academy.api.client.render.vfxgraph.sim.SimNode;
import org.academy.api.client.render.vfxgraph.sim.TrailSampler;

public final class OutputBlocks {
    private OutputBlocks() {
    }

    public static SimNode noop(VfxBlock ignoredBlock, PortValueSource ignoredPorts) {
        return (buf, ctx) -> {
        };
    }

    public static SimNode trail(VfxBlock block, PortValueSource ignoredPorts) {
        return new TrailSampler(BlockSim.layerFilter(block.properties()));
    }
}
