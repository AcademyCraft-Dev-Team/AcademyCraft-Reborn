package org.academy.mixin.common;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.server.time.TemporalRuntime;
import org.academy.internal.common.time.ClientBlockEntityTicks;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = Level.class, priority = 1900)
public abstract class MixinLevelTemporalScaling {
    @Unique
    private static TemporalRuntime.@Nullable BlockEntityTickHook academy$blockEntityTickHook;

    @Redirect(
            method = "tickBlockEntities",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/entity/TickingBlockEntity;tick()V"
            )
    )
    private void academy$dispatchScaledBlockEntityTicks(
            TickingBlockEntity ticker
    ) {
        var level = Level.class.cast(this);
        if (!(level instanceof ServerLevel serverLevel)) {
            if (level instanceof ClientBlockEntityTicks clientTicks) {
                clientTicks.academy$tickBlockEntityAtTemporalScale(ticker);
            } else {
                ticker.tick();
            }
            return;
        }
        var context = (MinecraftServerContext) serverLevel.getServer();
        if (!context.hasAcademyCraftServer()) {
            ticker.tick();
            return;
        }
        var runtime = (TemporalRuntime) context.getAcademyCraftServer().getTemporalService();
        var hook = academy$blockEntityTickHook;
        if (hook == null) academy$blockEntityTickHook = hook = TemporalRuntime.linkBlockEntityTickHook();
        hook.dispatch(runtime, serverLevel, ticker);
    }
}
