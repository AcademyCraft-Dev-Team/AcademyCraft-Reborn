package academy.validation.foreign.mixin;

import academy.validation.foreign.ForeignInputEventWriter;
import academy.validation.foreign.TemporalFixtureMod;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardInput.class)
public abstract class FixtureKeyboardInputMixin {
    @Inject(method = "tick", at = @At("TAIL"))
    private void fixture$clearInput(CallbackInfo callback) {
        if (TemporalFixtureMod.attacking) ForeignInputEventWriter.writeInput((ClientInput) (Object) this);
    }
}
