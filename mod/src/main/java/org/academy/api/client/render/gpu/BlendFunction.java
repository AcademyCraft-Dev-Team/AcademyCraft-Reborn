package org.academy.api.client.render.gpu;

import static org.academy.api.client.render.gpu.BlendFactor.*;
import static org.lwjgl.opengl.GL32C.*;

public record BlendFunction(BlendFactor sourceColor, BlendFactor destColor, BlendFactor sourceAlpha,
                            BlendFactor destAlpha, int equation) {
    public static final BlendFunction TRANSLUCENT = new BlendFunction(SRC_ALPHA, ONE_MINUS_SRC_ALPHA, ONE, ONE_MINUS_SRC_ALPHA);
    public static final BlendFunction TRANSLUCENT_PREMULTIPLIED_ALPHA = new BlendFunction(ONE, ONE_MINUS_SRC_ALPHA, ONE, ONE_MINUS_SRC_ALPHA);
    public static final BlendFunction ADDITIVE = new BlendFunction(ONE, ONE, ONE, ONE);
    public static final BlendFunction LIGHTNING = new BlendFunction(SRC_ALPHA, ONE, ONE, ONE);
    public static final BlendFunction MAX = new BlendFunction(ONE, ONE, ONE, ONE, GL_MAX);

    public BlendFunction(BlendFactor sourceColor, BlendFactor destColor, BlendFactor sourceAlpha, BlendFactor destAlpha) {
        this(sourceColor, destColor, sourceAlpha, destAlpha, GL_FUNC_ADD);
    }
}
