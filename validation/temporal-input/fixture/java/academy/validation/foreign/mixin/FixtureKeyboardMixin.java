package academy.validation.foreign.mixin;

import academy.validation.foreign.TemporalFixtureMod;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardHandler.class)
public abstract class FixtureKeyboardMixin {
    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void fixture$cancelKey(long handle, int action, KeyEvent event, CallbackInfo callback) {
        if (event.key() == TemporalFixtureMod.blockedKey
                || (TemporalFixtureMod.attacking || TemporalFixtureMod.consumeRawInput) && action != 0) {
            TemporalFixtureMod.rawKeyAttempts++;
            callback.cancel();
        }
    }
}
