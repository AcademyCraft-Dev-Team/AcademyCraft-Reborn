package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.level.portal.TeleportTransition;
import org.academy.internal.common.ability.accelerator.space.VectorSpaceRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The pearl event can be cancelled or retargeted. Observe the accepted teleport itself. */
@Mixin(ThrownEnderpearl.class)
public abstract class MixinVectorSpacePearl {
    @WrapOperation(method = "onHit", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayer;teleport(Lnet/minecraft/world/level/portal/TeleportTransition;)Lnet/minecraft/server/level/ServerPlayer;"))
    private ServerPlayer academy$observePlayerPearl(ServerPlayer owner, TeleportTransition transition,
                                                    Operation<ServerPlayer> original) {
        var level = owner.level();
        var from = owner.position();
        var arrived = original.call(owner, transition);
        if (arrived == owner) VectorSpaceRuntime.completed(owner, level, from, "pearl",
                ((ThrownEnderpearl) (Object) this).getUUID());
        return arrived;
    }

    @WrapOperation(method = "onHit", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;teleport(Lnet/minecraft/world/level/portal/TeleportTransition;)Lnet/minecraft/world/entity/Entity;"))
    private Entity academy$observeMobPearl(Entity owner, TeleportTransition transition, Operation<Entity> original) {
        var level = owner.level();
        var from = owner.position();
        var arrived = original.call(owner, transition);
        if (arrived == owner) VectorSpaceRuntime.completed(owner, level, from, "pearl",
                ((ThrownEnderpearl) (Object) this).getUUID());
        return arrived;
    }
}
