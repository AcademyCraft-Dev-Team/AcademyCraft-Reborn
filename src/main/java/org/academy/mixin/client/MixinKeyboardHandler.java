package org.academy.mixin.client;

import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.PreeditEvent;
import org.academy.api.client.hud.terminal.TerminalHud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * For InputSystem
 */
@Mixin(KeyboardHandler.class)
public abstract class MixinKeyboardHandler {
    @Inject(method = "charTyped", at = @At("HEAD"), cancellable = true)
    private void charTyped(long ignoredHandle, CharacterEvent event, CallbackInfo ci) {
        if (TerminalHud.Companion.handleCharacterInput(event)) {
            ci.cancel();
        }
    }

    @Inject(method = "preeditCallback", at = @At("HEAD"), cancellable = true)
    private void preeditCallback(long ignoredHandle, PreeditEvent event, CallbackInfo ci) {
        if (TerminalHud.Companion.handlePreeditInput(event)) {
            ci.cancel();
        }
    }
}
