package org.academy.addon.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.entity.ThrownTridentRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.projectile.ThrownTrident;
import org.academy.addon.client.renderer.special.DarkmatterTridentSpecialRenderer;
import org.academy.addon.registry.AddonItems;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ThrownTridentRenderer.class)
public abstract class MixinThrownTridentRenderer {
    @ModifyExpressionValue(
            method = "getTextureLocation(Lnet/minecraft/world/entity/projectile/ThrownTrident;)Lnet/minecraft/resources/ResourceLocation;",
            at = @At(
                    value = "FIELD",
                    target = "Lnet/minecraft/client/renderer/entity/ThrownTridentRenderer;TRIDENT_LOCATION:Lnet/minecraft/resources/ResourceLocation;"
            )
    )
    private ResourceLocation academy$useDarkmatterTexture(
            ResourceLocation vanillaTexture,
            @Local(argsOnly = true) ThrownTrident trident
    ) {
        return trident.getWeaponItem().is(AddonItems.DARKMATTER_TRIDENT.get())
                ? DarkmatterTridentSpecialRenderer.TEXTURE
                : vanillaTexture;
    }
}
