package org.academy.api.client.render.vfxgraph.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.vertex.VertexFormat;

record SequentialMesh(PrimitiveTopology topology, VertexFormat format, int vertices) {
    SequentialMesh {
        int group = switch (topology) {
            case QUADS -> 4;
            case TRIANGLES -> 3;
            case DEBUG_LINES -> 2;
            default -> throw new IllegalArgumentException("Unsupported topology " + topology);
        };
        if (vertices < 0 || vertices % group != 0) throw new IllegalArgumentException("Incomplete " + topology);
    }

    int indices() {
        return topology.indexCount(vertices);
    }

    int bytes() {
        return Math.multiplyExact(vertices, format.getVertexSize());
    }

    void validate(long size) {
        if (size != bytes()) throw new IllegalArgumentException("Expected " + bytes() + " vertex bytes, got " + size);
    }

    void draw(RenderPass pass, int instances) {
        var sequential = RenderSystem.getSequentialBuffer(topology);
        int count = indices();
        pass.setIndexBuffer(sequential.getBuffer(count), sequential.type());
        pass.drawIndexed(count, instances, 0, 0, 0);
    }
}
