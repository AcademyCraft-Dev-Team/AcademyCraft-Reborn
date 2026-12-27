package org.academy.api.client.render.gpu;

import static org.lwjgl.opengl.GL32C.*;

public enum FilterMode {
    LINEAR(GL_LINEAR),
    NEAREST(GL_NEAREST);

    final int value;

    FilterMode(int value) {
        this.value = value;
    }
}
