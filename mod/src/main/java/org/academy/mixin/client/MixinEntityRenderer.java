package org.academy.mixin.client;

import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import org.academy.internal.client.ability.aeromanip.HighSpeedJetHighlightClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderer.class)
public abstract class MixinEntityRenderer<T extends Entity, S extends EntityRenderState> {
    @Inject(method = "extractRenderState", at = @At("RETURN"))
    private void academy$highlightHighSpeedJetSupport(
            T entity,
            S state,
            float ignoredPartialTicks,
            CallbackInfo ignoredCi
    ) {
        if (HighSpeedJetHighlightClient.shouldHighlightEntity(entity)) {
            state.outlineColor = HighSpeedJetHighlightClient.WHITE_OUTLINE;
        }
    }
}
