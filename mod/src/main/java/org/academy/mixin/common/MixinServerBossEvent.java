package org.academy.mixin.common;

import net.minecraft.server.level.ServerBossEvent;
import org.academy.internal.common.entitycontrol.BossBarSuppressionBridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(ServerBossEvent.class)
public abstract class MixinServerBossEvent {
    @ModifyVariable(method = "setProgress", at = @At("HEAD"), argsOnly = true)
    private float academy$clampSuppressedProgress(float progress) {
        return BossBarSuppressionBridge.clampProgress((ServerBossEvent) (Object) this, progress);
    }
}
