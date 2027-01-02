package org.academy.api.client.render.vfxgraph.render;

import com.mojang.blaze3d.vertex.VertexFormat;
import org.academy.api.client.render.gpu.Graphics;
import org.academy.api.client.render.gpu.RenderPass;

record SequentialMesh(VertexFormat.Mode topology, VertexFormat format, int vertices) {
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
        var sequential = Graphics.getSequentialBuffer(topology);
        int count = indices();
        pass.setIndexBuffer(sequential.getBuffer(count), sequential.type());
        pass.drawIndexed(count, instances, 0, 0, 0);
    }
}
