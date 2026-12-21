package org.academy.api.client.render.vfxgraph.instance;

import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.nio.ByteBuffer;

public record InstanceGeometryFrame(@Nullable ByteBuffer vertices, int vertexCount,
                                    @Nullable ByteBuffer instances, int instanceCount, Vec3 origin) {
    public InstanceGeometryFrame(@Nullable ByteBuffer vertices, int vertexCount,
                                 @Nullable ByteBuffer instances, int instanceCount) {
        this(vertices, vertexCount, instances, instanceCount, Vec3.ZERO);
    }

    public InstanceGeometryFrame {
        if (vertexCount < 0 || instanceCount < 0) {
            throw new IllegalArgumentException("Negative instance geometry counts");
        }
        if (vertexCount > 0 && vertices == null) {
            throw new IllegalArgumentException("Instance geometry vertices required");
        }
        if (instanceCount > 0 && instances == null) {
            throw new IllegalArgumentException("Instance geometry instances required");
        }
    }

    public boolean isEmpty() {
        return vertexCount == 0 || instanceCount == 0;
    }
}
