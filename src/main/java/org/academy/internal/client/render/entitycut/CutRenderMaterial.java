package org.academy.internal.client.render.entitycut;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import org.academy.mixin.client.CutRenderSetupAccessor;
import org.academy.mixin.client.CutRenderTypeAccessor;
import org.academy.mixin.client.CutTextureBindingAccessor;
import org.jspecify.annotations.Nullable;

final class CutRenderMaterial {
    private CutRenderMaterial() {}

    static @Nullable RenderType forReplay(RenderType source) {
        var namespace = source.pipeline().getLocation().getNamespace();
        if ((namespace.equals("minecraft") || namespace.equals("academy")) && hasKnownAttributes(source)) {
            return source;
        }
        // Foreign passes can require buffers or uniforms their owning renderer normally provides.
        var setup = ((CutRenderTypeAccessor) source).academy$renderSetup();
        var textures = ((CutRenderSetupAccessor) (Object) setup).academy$textures();
        if (!(textures.get("Sampler0") instanceof CutTextureBindingAccessor texture)) return null;
        var location = texture.academy$textureLocation();
        if (source.hasBlending()) return RenderTypes.entityTranslucent(location, false);
        return source.pipeline().isCull() ? RenderTypes.entityCutoutCull(location) : RenderTypes.entityCutout(location, false);
    }

    private static boolean hasKnownAttributes(RenderType source) {
        for (var element : source.format().getElements()) {
            var known = DefaultVertexFormat.ENTITY.getElement(element.name());
            if (known == null || !known.format().equals(element.format())) return false;
        }
        return true;
    }
}
