package org.academy.mixin.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GlyphSource;
import net.minecraft.network.chat.FontDescription;
import org.academy.internal.client.gui.AcademyGuiFont;
import org.academy.internal.common.gui.AcademyTextStyle;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Font.class)
public abstract class MixinFont implements AcademyGuiFont.ProviderAccess {
    @Shadow
    @Final
    private Font.Provider provider;

    @Override
    public Font.Provider academy$getProvider() {
        return provider;
    }

    @Inject(method = "getGlyphSource", at = @At("HEAD"), cancellable = true)
    private void academy$selectGlyphSource(FontDescription description, CallbackInfoReturnable<GlyphSource> ci) {
        if (AcademyTextStyle.FONT.equals(description)) ci.setReturnValue(AcademyGuiFont.glyphs(provider));
    }
}
