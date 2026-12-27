package org.academy.internal.client.render.entitycut;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderType;
import org.jspecify.annotations.Nullable;

final class CutRenderMaterial {
    private CutRenderMaterial() {}

    static @Nullable RenderType forReplay(RenderType source) {
        if (source.mode() != VertexFormat.Mode.QUADS && source.mode() != VertexFormat.Mode.TRIANGLES) return null;
        return source.format().getElements().stream().allMatch(DefaultVertexFormat.NEW_ENTITY::contains) ? source : null;
    }
}
