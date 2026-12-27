package org.academy.mixin.client;

import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import org.academy.api.client.render.post.WorldSurfaceMasks;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public abstract class MixinChunkSectionsSurfaceMask {
    @Unique private boolean academy$replaying;

    @Shadow
    protected abstract void renderSectionLayer(RenderType type, double x, double y, double z, Matrix4f view, Matrix4f projection);

    @Inject(method = "renderSectionLayer", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/client/renderer/RenderType;setupRenderState()V"))
    private void academy$transparentSurface(RenderType type, double x, double y, double z,
                                            Matrix4f view, Matrix4f projection, CallbackInfo ci) {
        if (type != RenderType.translucent() || !WorldSurfaceMasks.active()) return;
        if (academy$replaying) {
            var target = WorldSurfaceMasks.transparent();
            if (target != null) target.bindWrite(true);
            return;
        }
        var capturedView = new Matrix4f(view);
        var capturedProjection = new Matrix4f(projection);
        WorldSurfaceMasks.recordTranslucent(() -> {
            academy$replaying = true;
            try {
                renderSectionLayer(type, x, y, z, capturedView, capturedProjection);
            } finally {
                academy$replaying = false;
            }
        });
    }
}
