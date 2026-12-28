package org.academy.mixin.client;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LevelTargetBundle;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureManager;
import org.academy.api.client.render.post.WorldSurfaceMasks;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(LevelRenderer.class)
public abstract class MixinChunkSectionsSurfaceMask {
    @Shadow @Final private TextureManager textureManager;
    @Shadow private @Nullable GpuSampler chunkLayerSampler;
    @Shadow @Final public LevelTargetBundle targets;

    @Shadow
    private ChunkSectionsToRender.@Nullable ImprovedFogTextures getImprovedFogTextures() {
        throw new AssertionError();
    }

    @ModifyArg(method = "addMainPass", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/framegraph/FramePass;executes(Ljava/lang/Runnable;)V"))
    private Runnable academy$captureSurfaceMasks(Runnable render,
                                                @Local(argsOnly = true) ChunkSectionsToRender chunks,
                                                @Local(argsOnly = true) FeatureRenderDispatcher.PreparedFrame frame) {
        if (!WorldSurfaceMasks.active()) return render;
        return () -> {
            render.run();
            var sampler = chunkLayerSampler;
            if (sampler == null) return;
            var atlas = textureManager.getTexture(TextureAtlas.LOCATION_BLOCKS).textureView();
            WorldSurfaceMasks.captureMasks(sampler, atlas, pass -> {
                var nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
                pass.setUniform("WaterMaskSampler", targets.waterMask.get().getColorTextureView(), nearest);
                chunks.renderGroup(ChunkSectionLayerGroup.TRANSLUCENT, pass, sampler, atlas,
                        getImprovedFogTextures(), false, frame.hasAnyWaterMask());
            });
        };
    }
}
