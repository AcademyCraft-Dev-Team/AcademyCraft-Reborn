package org.academy.api.client.render.gpu;

import org.jspecify.annotations.Nullable;

public record DepthStencilState(CompareOp comparison, boolean depthWrite, float bias, float slope,
                                @Nullable StencilTest stencil) {
    public static final DepthStencilState DEFAULT = new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, true);

    public DepthStencilState(CompareOp comparison, boolean depthWrite) {
        this(comparison, depthWrite, 0, 0, null);
    }
}
