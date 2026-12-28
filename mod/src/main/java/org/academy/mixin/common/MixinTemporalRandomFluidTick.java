package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.server.time.TemporalRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(FluidState.class)
public abstract class MixinTemporalRandomFluidTick {
    @WrapOperation(method = "randomTick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/material/Fluid;randomTick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/material/FluidState;Lnet/minecraft/util/RandomSource;)V"))
    private void academy$dispatchRandomFluidTick(
            Fluid fluid,
            ServerLevel level,
            BlockPos position,
            FluidState state,
            RandomSource random,
            Operation<Void> original
    ) {
        var context = (MinecraftServerContext) level.getServer();
        if (!context.hasAcademyCraftServer()) {
            original.call(fluid, level, position, state, random);
            return;
        }
        var runtime = (TemporalRuntime) context.getAcademyCraftServer().getTemporalService();
        runtime.dispatchRandomFluidTick(state, level, position, random,
                (current, pos) -> original.call(current.getType(), level, pos, current, random));
    }
}
