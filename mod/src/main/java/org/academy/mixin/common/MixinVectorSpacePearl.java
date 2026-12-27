package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ThrownEnderpearl;
import net.minecraft.world.level.portal.DimensionTransition;
import org.academy.internal.common.ability.accelerator.space.VectorSpaceRuntime;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ThrownEnderpearl.class)
public abstract class MixinVectorSpacePearl {
    @WrapOperation(method = "onHit", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;changeDimension(Lnet/minecraft/world/level/portal/DimensionTransition;)Lnet/minecraft/world/entity/Entity;"))
    private @Nullable Entity academy$observePearl(Entity owner, DimensionTransition transition, Operation<@Nullable Entity> original) {
        var level = owner.level();
        var from = owner.position();
        var arrived = original.call(owner, transition);
        if (arrived == owner) VectorSpaceRuntime.completed(owner, level, from, "pearl",
                ((ThrownEnderpearl) (Object) this).getUUID());
        return arrived;
    }
}
