package org.academy.mixin.client;

import net.minecraft.client.renderer.rendertype.RenderSetup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

@Mixin(RenderSetup.class)
public interface CutRenderSetupAccessor {
    @Accessor("textures")
    Map<String, ?> academy$textures();
}
