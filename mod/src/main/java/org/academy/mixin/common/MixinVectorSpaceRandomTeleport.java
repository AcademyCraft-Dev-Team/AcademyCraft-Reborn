package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.entity.monster.EnderMan;
import org.academy.internal.common.ability.accelerator.space.VectorSpaceRuntime;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(EnderMan.class)
public abstract class MixinVectorSpaceRandomTeleport {
    @WrapMethod(method = "teleport(DDD)Z")
    private boolean academy$observeEndermanTeleport(double x, double y, double z, Operation<Boolean> original) {
        var subject = EnderMan.class.cast(this);
        var level = subject.level();
        var from = subject.position();
        var success = original.call(x, y, z);
        if (success) VectorSpaceRuntime.completed(subject, level, from, "enderman", null);
        return success;
    }
}
