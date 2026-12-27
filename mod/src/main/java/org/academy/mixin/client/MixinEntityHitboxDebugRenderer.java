package org.academy.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.academy.internal.common.world.entity.structure.NativeStructureProjectionEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderDispatcher.class)
public abstract class MixinEntityHitboxDebugRenderer {
    @Inject(method = "renderHitbox", at = @At("HEAD"), cancellable = true)
    private static void academy$skipProjectionEnvelope(PoseStack pose, VertexConsumer vertices, Entity entity,
                                                       float partialTick, float red, float green, float blue,
                                                       CallbackInfo ci) {
        if (entity instanceof NativeStructureProjectionEntity) ci.cancel();
    }
}
