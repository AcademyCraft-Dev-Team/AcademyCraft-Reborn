package org.academy.mixin.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.academy.internal.common.world.entity.structure.NativeStructureProjectionEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderDispatcher.class)
public abstract class MixinLevelExtractorNativeStructureProjection {
    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
    private void academy$cullProjectionBounds(Entity entity, Frustum ignoredFrustum, double ignoredX, double ignoredY, double ignoredZ,
                                              CallbackInfoReturnable<Boolean> callback) {
        if (entity instanceof NativeStructureProjectionEntity projection
                && (entity.level() != Minecraft.getInstance().level || entity.isRemoved() || projection.view().isEmpty())) {
            callback.setReturnValue(false);
        }
    }
}
