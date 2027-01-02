package org.academy.mixin.client;

import org.academy.internal.client.animation.YsmPlayerPose;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.List;

@Pseudo
@Mixin(targets = "com.elfmcys.yesstevemodel.O0OOo0OoOoo0o0o0oO000o00", remap = false)
abstract class MixinYsmModel implements YsmPlayerPose.Model {
    @Shadow
    public abstract List<?> oOo0OO0O0o000OO0O000oo0o();

    @Unique
    private @Nullable YsmPlayerPose academy$pose;

    @Override
    public YsmPlayerPose academy$playerPose() {
        if (academy$pose == null) academy$pose = new YsmPlayerPose(oOo0OO0O0o000OO0O000oo0o());
        return academy$pose;
    }
}
