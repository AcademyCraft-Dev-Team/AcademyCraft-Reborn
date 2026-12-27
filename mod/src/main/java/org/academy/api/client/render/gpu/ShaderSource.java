package org.academy.api.client.render.gpu;

import net.minecraft.resources.ResourceLocation;
import org.jspecify.annotations.Nullable;

public interface ShaderSource extends AutoCloseable {
    record CachedIncludeSource(String source) {}

    @Nullable String getShader(ResourceLocation id, ShaderType type);
    @Nullable CachedIncludeSource getInclude(ResourceLocation id);
}
