package org.academy.mixin.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import org.academy.internal.client.ability.AbilityAttackInput;
import org.academy.internal.client.time.TemporalClientRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyMapping.class)
public abstract class MixinKeyMapping {
    @Inject(method = "click", at = @At("HEAD"))
    private static void academy$observeAttackClick(InputConstants.Key key, CallbackInfo ignoredCi) {
        TemporalClientRuntime.runInputFallback(() -> AbilityAttackInput.keyClicked(key));
    }
}
