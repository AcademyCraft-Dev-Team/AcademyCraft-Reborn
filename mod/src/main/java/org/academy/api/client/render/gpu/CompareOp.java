package org.academy.api.client.render.gpu;

import static org.lwjgl.opengl.GL32C.*;

public enum CompareOp {
    ALWAYS_PASS(GL_ALWAYS),
    EQUAL(GL_EQUAL),
    GREATER_THAN_OR_EQUAL(GL_GEQUAL),
    LESS_THAN_OR_EQUAL(GL_LEQUAL),
    GREATER_THAN(GL_GREATER),
    LESS_THAN(GL_LESS);

    final int value;

    CompareOp(int value) {
        this.value = value;
    }
}
