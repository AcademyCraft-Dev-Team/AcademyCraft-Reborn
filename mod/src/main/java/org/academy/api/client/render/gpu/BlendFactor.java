package org.academy.api.client.render.gpu;

import static org.lwjgl.opengl.GL32C.*;

public enum BlendFactor {
    SRC_ALPHA(GL_SRC_ALPHA),
    ONE_MINUS_SRC_ALPHA(GL_ONE_MINUS_SRC_ALPHA),
    ONE(GL_ONE),
    ZERO(GL_ZERO);

    final int value;

    BlendFactor(int value) {
        this.value = value;
    }
}
