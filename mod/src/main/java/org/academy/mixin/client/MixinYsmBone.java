package org.academy.mixin.client;

import org.academy.internal.client.animation.YsmPlayerPose;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

@Pseudo
@Mixin(targets = "com.elfmcys.yesstevemodel.O0o0OoO0O0ooo0o0ooo0OOOo", remap = false)
abstract class MixinYsmBone implements YsmPlayerPose.Bone {
    @Shadow
    public abstract String oOo0OO0O0o000OO0O000oo0o();

    @Override
    public String academy$boneName() {
        return oOo0OO0O0o000OO0O000oo0o();
    }
}
