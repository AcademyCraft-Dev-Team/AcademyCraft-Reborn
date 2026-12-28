package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import org.academy.api.client.render.post.WorldSurfaceMasks;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelRenderer.class)
public abstract class MixinChunkSectionsSurfaceMask {
    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;renderSectionLayer(Lnet/minecraft/client/renderer/RenderType;DDDLorg/joml/Matrix4f;Lorg/joml/Matrix4f;)V"))
    private void academy$transparentSurface(LevelRenderer renderer, RenderType type, double x, double y, double z,
                                            Matrix4f view, Matrix4f projection, Operation<Void> original) {
        original.call(renderer, type, x, y, z, view, projection);
        if (type == RenderType.translucent() && WorldSurfaceMasks.active()) {
            WorldSurfaceMasks.recordTranslucent(() -> original.call(renderer, type, x, y, z, view, projection));
        }
    }
}
