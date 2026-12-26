package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.Entity;
import org.academy.internal.common.world.entity.misaka.protection.MisakaLifecycleGuard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Consumer;
import java.util.stream.Stream;

@Mixin(PlayerList.class)
public abstract class MixinMisakaPlayerList {
    @WrapOperation(method = "remove", at = @At(value = "INVOKE", target = "Ljava/util/stream/Stream;forEach(Ljava/util/function/Consumer;)V"))
    private void academy$finishMisakaPassengerUnload(Stream<Entity> passengers,
                                                     Consumer<Entity> action,
                                                     Operation<Void> original, @Local(argsOnly = true) ServerPlayer player) {
        var savedPassengers = passengers.toList();
        MisakaLifecycleGuard.enterLogout(player, savedPassengers);
        try {
            original.call(savedPassengers.stream(), action);
        } finally {
            MisakaLifecycleGuard.endLogout(player);
        }
    }
}
