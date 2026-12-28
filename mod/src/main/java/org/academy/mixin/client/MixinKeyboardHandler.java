package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.PreeditEvent;
import org.academy.api.client.hud.terminal.TerminalHud;
import org.academy.internal.client.time.TemporalClientRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardHandler.class)
public abstract class MixinKeyboardHandler {
    @WrapMethod(method = "keyPress")
    private void academy$routeKey(long handle, @KeyEvent.Action int action, KeyEvent event, Operation<Void> original) {
        TemporalClientRuntime.routeInputFallback(() -> TemporalClientRuntime.beginKeyboardInput(handle, action, event),
                () -> original.call(handle, action, event));
    }

    @Inject(method = "charTyped", at = @At("HEAD"), cancellable = true)
    private void charTyped(long ignoredHandle, CharacterEvent event, CallbackInfo ci) {
        if (TerminalHud.Companion.handleCharacterInput(event)) {
            ci.cancel();
        }
    }

    @Inject(method = "textEditing", at = @At("HEAD"), cancellable = true)
    private void textEditing(long ignoredHandle, PreeditEvent event, CallbackInfo ci) {
        if (TerminalHud.Companion.handlePreeditInput(event)) {
            ci.cancel();
        }
    }
}
