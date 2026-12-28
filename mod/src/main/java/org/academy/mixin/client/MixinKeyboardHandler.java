package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.KeyboardHandler;
import org.academy.api.client.input.CharacterEvent;
import org.academy.api.client.input.KeyEvent;
import org.academy.api.client.hud.terminal.TerminalHud;
import org.academy.internal.client.time.TemporalClientRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardHandler.class)
public abstract class MixinKeyboardHandler {
    @WrapMethod(method = "keyPress")
    private void academy$routeKey(long handle, int key, int scanCode, int action, int modifiers, Operation<Void> original) {
        var event = new KeyEvent(key, scanCode, modifiers);
        TemporalClientRuntime.routeInputFallback(() -> TemporalClientRuntime.beginKeyboardInput(handle, action, event),
                () -> original.call(handle, key, scanCode, action, modifiers));
    }

    @Inject(method = "charTyped", at = @At("HEAD"), cancellable = true)
    private void charTyped(long ignoredHandle, int codepoint, int modifiers, CallbackInfo ci) {
        if (TerminalHud.Companion.handleCharacterInput(new CharacterEvent(codepoint, modifiers))) {
            ci.cancel();
        }
    }
}
