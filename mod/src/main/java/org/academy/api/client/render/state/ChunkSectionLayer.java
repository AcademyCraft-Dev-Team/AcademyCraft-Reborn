package org.academy.api.client.render.state;

import net.minecraft.client.renderer.RenderType;

public enum ChunkSectionLayer {
    SOLID,
    CUTOUT,
    TRANSLUCENT;

    public static ChunkSectionLayer of(RenderType type) {
        if (type == RenderType.translucent() || type == RenderType.translucentMovingBlock()) return TRANSLUCENT;
        return type == RenderType.solid() ? SOLID : CUTOUT;
    }
}
