package academy.validation.foreign.mixin;

import academy.validation.foreign.TemporalFixtureMod;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public abstract class FixtureMouseMixin {
    @Inject(method = "onButton", at = @At("HEAD"), cancellable = true)
    private void fixture$cancelMouse(long handle, MouseButtonInfo button, int action, CallbackInfo callback) {
        if ((TemporalFixtureMod.attacking || TemporalFixtureMod.consumeRawInput) && action != 0) {
            TemporalFixtureMod.rawMouseAttempts++;
            callback.cancel();
        }
    }
}
