package academy.validation.foreign.mixin;

import academy.validation.foreign.TemporalFixtureMod;
import net.minecraft.client.input.KeyEvent;
import org.academy.api.client.input.InputSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = InputSystem.class, remap = false)
public abstract class FixtureInputSystemMixin {
    @Inject(method = "handleKey", at = @At("HEAD"), cancellable = true)
    private static void fixture$cancelKey(int action, KeyEvent event, CallbackInfo original, CallbackInfo callback) {
        if (TemporalFixtureMod.attacking && action != 0) callback.cancel();
    }

    @Inject(method = "handleMouseButton", at = @At("HEAD"), cancellable = true)
    private static void fixture$cancelMouse(int button, int action, int modifiers,
                                           CallbackInfo original, CallbackInfo callback) {
        if (TemporalFixtureMod.attacking && action != 0) callback.cancel();
    }
}
