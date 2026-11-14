package academy.validation.foreign.mixin;

import academy.validation.foreign.TemporalFixtureMod;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = Minecraft.class, priority = 2000)
public abstract class FixtureMinecraftMixin {
    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
    private void fixture$replaceAttack(CallbackInfoReturnable<Boolean> callback) {
        if (!TemporalFixtureMod.replaceAttack) return;
        TemporalFixtureMod.replacementAttempts++;
        callback.setReturnValue(false);
    }

    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void fixture$replaceHeldAttack(boolean down, CallbackInfo callback) {
        if (down && TemporalFixtureMod.replaceAttack) {
            TemporalFixtureMod.replacementAttempts++;
            callback.cancel();
        }
    }

    @Inject(method = "handleKeybinds", at = @At("HEAD"), cancellable = true)
    private void fixture$consumeKeybinds(CallbackInfo callback) {
        if (TemporalFixtureMod.cancelKeybinds) callback.cancel();
    }
}
