package org.academy.api.client.render.gpu;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.joml.Vector4f;
import org.joml.Vector4fc;

import java.util.Arrays;

public final class DynamicUniforms implements AutoCloseable {
    private final DynamicGpuDataStorageMapped<DynamicGpuData.Transform> transforms =
            new DynamicGpuDataStorageMapped<>("Transforms", 176, GpuBuffer.USAGE_UNIFORM, 256);

    public GpuBufferSlice writeTransform(Matrix4fc modelView) {
        return writeTransform(modelView, new Vector4f(1), new Vector3f(), new Matrix4f());
    }

    public GpuBufferSlice writeTransform(Matrix4fc modelView, Vector4fc color, Vector3fc offset, Matrix4fc texture) {
        return transforms.writeData(new DynamicGpuData.Transform(modelView, color, offset, texture));
    }

    public GpuBufferSlice[] writeTransforms(DynamicGpuData.Transform[] values) {
        return Arrays.stream(values).map(transforms::writeData).toArray(GpuBufferSlice[]::new);
    }

    public void endFrame() {
        transforms.endFrame();
    }

    @Override
    public void close() {
        transforms.close();
    }
}
