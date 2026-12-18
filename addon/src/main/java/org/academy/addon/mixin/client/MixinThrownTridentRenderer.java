package org.academy.addon.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.entity.ThrownTridentRenderer;
import net.minecraft.client.renderer.entity.state.ThrownTridentRenderState;
import net.minecraft.resources.Identifier;
import org.academy.addon.client.renderer.special.DarkmatterTridentSpecialRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ThrownTridentRenderer.class)
public abstract class MixinThrownTridentRenderer {
    @ModifyExpressionValue(
            method = "submit",
            at = @At(
                    value = "FIELD",
                    target = "Lnet/minecraft/client/renderer/entity/ThrownTridentRenderer;TRIDENT_LOCATION:Lnet/minecraft/resources/Identifier;"
            )
    )
    private Identifier academy$useDarkmatterTexture(
            Identifier vanillaTexture,
            @Local(argsOnly = true) ThrownTridentRenderState state
    ) {
        return Boolean.TRUE.equals(state.getRenderData(DarkmatterTridentSpecialRenderer.PROJECTILE_CONTEXT_KEY))
                ? DarkmatterTridentSpecialRenderer.TEXTURE
                : vanillaTexture;
    }
}
