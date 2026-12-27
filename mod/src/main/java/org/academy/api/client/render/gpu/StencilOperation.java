package org.academy.api.client.render.gpu;

import static org.lwjgl.opengl.GL32C.*;

public enum StencilOperation {
    KEEP(GL_KEEP),
    REPLACE(GL_REPLACE);

    final int value;

    StencilOperation(int value) {
        this.value = value;
    }
}
