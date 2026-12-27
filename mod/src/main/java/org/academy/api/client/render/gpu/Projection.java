package org.academy.api.client.render.gpu;

import org.joml.Matrix4f;

public final class Projection {
    final Matrix4f matrix = new Matrix4f();

    public void setupOrtho(float near, float far, float width, float height, boolean invertY) {
        matrix.setOrtho(0, width, invertY ? height : 0, invertY ? 0 : height, near, far);
    }
}
