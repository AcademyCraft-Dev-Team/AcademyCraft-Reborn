package org.academy.mixin.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import org.academy.internal.client.render.erosion.ErosionRegion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(RenderRegionCache.class)
public abstract class MixinRenderRegionCache {
    @Inject(method = "createRegion(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/SectionPos;Z)Lnet/minecraft/client/renderer/chunk/RenderChunkRegion;",
            at = @At("RETURN"))
    private void academy$captureRegion(Level level, SectionPos section, boolean nullForEmpty,
                                        CallbackInfoReturnable<RenderChunkRegion> result) {
        if (level instanceof ClientLevel client && result.getReturnValue() instanceof ErosionRegion.Capture region) {
            region.academy$capture(client, section.asLong());
        }
    }
}
