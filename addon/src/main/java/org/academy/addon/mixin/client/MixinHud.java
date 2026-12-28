package org.academy.addon.mixin.client;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.util.Mth;
import org.academy.addon.client.mentalout.ControlledPlayerHudRenderer;
import org.academy.addon.client.mentalout.MentalIntrusionClientState;
import org.academy.addon.client.mentalout.MentalResistanceClientState;
import org.academy.addon.client.mentalout.PlayerControlClientState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Hud.class)
public abstract class MixinHud {
    @Inject(method = "extractCrosshair", at = @At("HEAD"), cancellable = true)
    private void academyAddon$extractCrosshair(GuiGraphicsExtractor ignoredGraphics, DeltaTracker ignoredDeltaTracker, CallbackInfo ci) {
        if (MentalIntrusionClientState.isActive() && !PlayerControlClientState.isController()
                || PlayerControlClientState.isSubject()) ci.cancel();
    }

    @Inject(method = "extractHotbar", at = @At("HEAD"), cancellable = true)
    private void academyAddon$replaceControlledHotbar(
            GuiGraphicsExtractor ignoredGraphics,
            DeltaTracker ignoredDeltaTracker,
            CallbackInfo ci
    ) {
        if (PlayerControlClientState.isController()
                && PlayerControlClientState.targetViewState() != null) ci.cancel();
    }

    @Inject(method = {
            "extractContextualInfoBarBackground",
            "extractExperienceLevel",
            "extractContextualInfoBar",
            "maybeExtractSelectedItemName"
    }, at = @At("HEAD"), cancellable = true)
    private void academyAddon$replaceControlledStatus(
            GuiGraphicsExtractor ignoredGraphics,
            DeltaTracker ignoredDeltaTracker,
            CallbackInfo ci
    ) {
        if (PlayerControlClientState.isController()
                && PlayerControlClientState.targetViewState() != null) ci.cancel();
    }

    @Inject(method = "extractPlayerHealth", at = @At("HEAD"), cancellable = true)
    private void academyAddon$replaceControlledPlayerHealth(
            GuiGraphicsExtractor ignoredGraphics,
            CallbackInfo ci
    ) {
        if (PlayerControlClientState.isController()
                && PlayerControlClientState.targetViewState() != null) ci.cancel();
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void academyAddon$extractMentalPerceptionOverlay(
            GuiGraphicsExtractor graphics,
            DeltaTracker deltaTracker,
            CallbackInfo ignoredCi
    ) {
        if (PlayerControlClientState.isController()) {
            ControlledPlayerHudRenderer.extract(graphics, deltaTracker);
        }
        if (!MentalIntrusionClientState.isActive() && !MentalIntrusionClientState.hasFilters()
                && !PlayerControlClientState.isActive()
                && !MentalResistanceClientState.isActive()) return;
        var width = graphics.guiWidth();
        var height = graphics.guiHeight();
        var pulse = (int) (32 + (Mth.sin(System.nanoTime() * 0.000000003) + 1.0) * 20);
        var color = (pulse << 24) | (MentalIntrusionClientState.hasFilters() ? 0xFF9A1F : 0xFFE066);
        var accent = (Math.min(255, pulse + 34) << 24) | 0xFFF2A6;
        graphics.fill(0, 0, width, 3, color);
        graphics.fill(0, height - 3, width, height, color);
        graphics.fill(0, 3, 3, height - 3, color);
        graphics.fill(width - 3, 3, width, height - 3, color);
        graphics.fill(0, 0, 14, 2, accent);
        graphics.fill(width - 14, 0, width, 2, accent);
        graphics.fill(0, height - 2, 14, height, accent);
        graphics.fill(width - 14, height - 2, width, height, accent);
        if (PlayerControlClientState.isActive() || MentalResistanceClientState.isActive()) {
            var barWidth = Math.clamp(width / 5, 80, 160);
            var left = (width - barWidth) / 2;
            var top = PlayerControlClientState.isController() ? height - 65 : height - 18;
            graphics.fill(left - 1, top - 1, left + barWidth + 1, top + 7, 0xB0000000);
            var struggleProgress = MentalResistanceClientState.isActive()
                    ? MentalResistanceClientState.progress()
                    : PlayerControlClientState.struggle() / 100.0f;
            graphics.fill(left, top,
                    left + Math.round(barWidth * struggleProgress),
                    top + 6, 0xE0FF9A1F);
            var maxCp = PlayerControlClientState.controllerMaxCp();
            if (maxCp > 0.0f) {
                graphics.fill(left, top + 9,
                        left + Math.round(barWidth * Mth.clamp(
                                PlayerControlClientState.controllerCp() / maxCp, 0.0f, 1.0f)),
                        top + 11, 0xE0FFE066);
            }
        }
    }
}
