package org.academy.mixin.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import org.academy.internal.client.gui.AcademyGuiFont;
import org.academy.internal.common.gui.AcademyTextStyle;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Function;

@Mixin(Font.class)
public abstract class MixinFont implements AcademyGuiFont.ProviderAccess {
    @Shadow @Final private Function<ResourceLocation, FontSet> fonts;

    @Override
    public FontSet academy$getFontSet(ResourceLocation name) {
        return fonts.apply(name);
    }

    @Inject(method = "getFontSet", at = @At("HEAD"), cancellable = true)
    private void academy$selectFontSet(ResourceLocation name, CallbackInfoReturnable<FontSet> ci) {
        if (AcademyTextStyle.FONT.equals(name)) {
            ci.setReturnValue(AcademyGuiFont.glyphs(fonts.apply(Style.DEFAULT_FONT)));
        }
    }
}
