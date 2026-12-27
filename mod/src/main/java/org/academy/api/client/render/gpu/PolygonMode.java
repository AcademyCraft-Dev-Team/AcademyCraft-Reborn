package org.academy.api.client.render.gpu;

import static org.lwjgl.opengl.GL32C.*;

public enum PolygonMode {
    FILL(GL_FILL),
    LINE(GL_LINE);

    final int value;

    PolygonMode(int value) {
        this.value = value;
    }
}
