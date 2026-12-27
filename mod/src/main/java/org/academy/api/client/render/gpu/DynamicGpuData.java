package org.academy.api.client.render.gpu;

import org.joml.Matrix4fc;
import org.joml.Vector3fc;
import org.joml.Vector4fc;

import java.nio.ByteBuffer;

@FunctionalInterface
public interface DynamicGpuData {
    void write(ByteBuffer bytes);

    record Transform(Matrix4fc modelView, Vector4fc color, Vector3fc offset, Matrix4fc texture) implements DynamicGpuData {
        @Override
        public void write(ByteBuffer bytes) {
            Std140Builder.intoBuffer(bytes).putMat4f(modelView).putVec4(color)
                    .putVec3(offset).putMat4f(texture).putFloat(1F);
        }
    }
}
