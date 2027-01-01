package org.academy.api.client.render.vfxgraph.instance;

import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.nio.ByteBuffer;
import java.util.Objects;

public final class InstanceGeometryBuffer {
    private @Nullable ByteBuffer vertices;
    private int vertexCount;
    private @Nullable ByteBuffer instances;
    private int instanceCount;
    private Vec3 origin = Vec3.ZERO;

    private static ByteBuffer copy(ByteBuffer source, int bytes) {
        if (bytes > source.limit()) throw new IllegalArgumentException("Truncated instance geometry");
        var copy = ByteBuffer.allocateDirect(bytes).order(source.order());
        copy.put(source.slice(0, bytes)).flip();
        return copy.asReadOnlyBuffer().order(source.order());
    }

    public void setFrame(@Nullable InstanceGeometryFrame frame) {
        if (frame == null) {
            vertices = null;
            vertexCount = 0;
            instances = null;
            instanceCount = 0;
            origin = Vec3.ZERO;
            return;
        }
        vertices = frame.vertices();
        vertexCount = frame.vertexCount();
        instances = frame.instances();
        instanceCount = frame.instanceCount();
        origin = frame.origin();
    }

    public long byteSize() {
        return isEmpty() ? 0 : 20L * vertexCount + 64L * instanceCount;
    }

    public InstanceGeometryBuffer snapshot() {
        var copy = new InstanceGeometryBuffer();
        if (!isEmpty()) {
            copy.setFrame(new InstanceGeometryFrame(copy(Objects.requireNonNull(vertices), Math.multiplyExact(20, vertexCount)),
                    vertexCount, copy(Objects.requireNonNull(instances), Math.multiplyExact(64, instanceCount)),
                    instanceCount, origin));
        }
        return copy;
    }

    public Vec3 origin() {
        return origin;
    }

    public @Nullable ByteBuffer vertices() {
        return vertices;
    }

    public int vertexCount() {
        return vertexCount;
    }

    public @Nullable ByteBuffer instances() {
        return instances;
    }

    public int instanceCount() {
        return instanceCount;
    }

    public boolean isEmpty() {
        return vertexCount == 0 || instanceCount == 0;
    }
}
