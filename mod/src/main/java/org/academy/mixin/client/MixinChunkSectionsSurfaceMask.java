package org.academy.mixin.client;

import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.oit.OitStage;
import org.academy.api.client.render.post.WorldSurfaceMasks;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChunkSectionsToRender.class)
public abstract class MixinChunkSectionsSurfaceMask {
    @Inject(method = "renderLayers", at = @At("HEAD"))
    private void academy$transparentSurface(ChunkSectionLayer[] layers, GpuSampler sampler, RenderPass pass,
                                            GpuTextureView atlas, GpuTextureView lightmap,
                                            ChunkSectionsToRender.@Nullable ImprovedFogTextures fog, boolean wireframe,
                                            @Nullable OitStage stage, boolean hasWaterMask, CallbackInfo ci) {
        for (var layer : layers) {
            if (layer == ChunkSectionLayer.TRANSLUCENT) {
                WorldSurfaceMasks.recordTranslucent((ChunkSectionsToRender) (Object) this, sampler, atlas);
                return;
            }
        }
    }
}
