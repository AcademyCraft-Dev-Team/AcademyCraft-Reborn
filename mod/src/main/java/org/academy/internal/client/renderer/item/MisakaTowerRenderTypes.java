package org.academy.internal.client.renderer.item;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

public final class MisakaTowerRenderTypes {
    private MisakaTowerRenderTypes() {}

    static RenderType body(ResourceLocation texture) {
        return RenderType.entityCutout(texture);
    }

    static RenderType outline(ResourceLocation texture) {
        return RenderType.entityCutoutNoCullZOffset(texture);
    }
}
