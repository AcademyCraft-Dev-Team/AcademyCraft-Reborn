package org.academy.api.client.render.gpu;

import static org.lwjgl.opengl.GL32C.*;

public enum AddressMode {
    REPEAT(GL_REPEAT),
    CLAMP_TO_EDGE(GL_CLAMP_TO_EDGE);

    final int value;

    AddressMode(int value) {
        this.value = value;
    }
}
