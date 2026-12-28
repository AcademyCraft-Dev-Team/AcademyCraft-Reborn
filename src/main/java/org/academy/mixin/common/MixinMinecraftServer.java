package org.academy.mixin.common;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.clock.ServerClockManager;
import org.academy.AcademyCraftServer;
import org.academy.AcademyCraftConfig;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.server.time.TemporalRuntime;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

@SuppressWarnings("AddedMixinMembersNamePattern")
@Mixin(value = MinecraftServer.class, priority = 2000)
public abstract class MixinMinecraftServer implements MinecraftServerContext {
    @Unique
    @Nullable
    private AcademyCraftServer academyCraftServer;

    @Unique
    @Nullable
    private volatile AcademyCraftConfig academyCraftServerConfig;

    @Override
    public AcademyCraftConfig getAcademyCraftServerConfig() {
        var config = academyCraftServerConfig;
        if (config == null) {
            synchronized (this) {
                config = academyCraftServerConfig;
                if (config == null) {
                    config = AcademyCraftServer.loadServerConfig(getMinecraftServer().getServerDirectory());
                    academyCraftServerConfig = config;
                }
            }
        }
        return config;
    }

    @Inject(method = "halt", at = @At("HEAD"))
    private void halt(boolean ignoredWait, CallbackInfo ignoredCi) {
        getAcademyCraftServer().getAbilitySystemServer().halt();
    }

    @Inject(method = "tickServer", at = @At("HEAD"))
    private void academy$beginTemporalHeartbeat(
            BooleanSupplier ignoredHaveTime,
            CallbackInfo ignoredCi
    ) {
        var runtime = academy$temporalRuntime();
        if (runtime != null) runtime.beginServerHeartbeat();
    }

    @Inject(method = "tickServer", at = @At("TAIL"))
    private void academy$finishTemporalHeartbeat(
            BooleanSupplier ignoredHaveTime,
            CallbackInfo ignoredCi
    ) {
        var runtime = academy$temporalRuntime();
        if (runtime != null) runtime.finishServerHeartbeat();
    }

    @Redirect(
            method = "tickChildren",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/clock/ServerClockManager;tick()V"
            )
    )
    private void academy$dispatchServerClockTicks(ServerClockManager manager) {
        var runtime = academy$temporalRuntime();
        if (runtime == null) {
            manager.tick();
            return;
        }
        runtime.dispatchServerClockTicks(manager::tick);
    }

    @Redirect(method = "forceGameTimeSynchronization", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;getGameTime()J"))
    private long academy$syncGlobalClockCursor(ServerLevel overworld) {
        var runtime = academy$temporalRuntime();
        long fallback = overworld.getGameTime();
        return runtime == null ? fallback : runtime.serverClockTime(fallback);
    }

    @Inject(method = "waitUntilNextTick", at = @At("RETURN"), require = 0)
    private void academy$compensateTemporalWallClockDebt(CallbackInfo ignoredCi) {
        var runtime = academy$temporalRuntime();
        if (runtime != null) runtime.compensateWallClockDebt();
    }

    @Unique
    @Nullable
    private TemporalRuntime academy$temporalRuntime() {
        if (academyCraftServer == null) return null;
        return (TemporalRuntime) academyCraftServer.getTemporalService();
    }

    @Override
    public boolean hasAcademyCraftServer() {
        return academyCraftServer != null;
    }

    @Override
    public AcademyCraftServer getAcademyCraftServer() {
        if (academyCraftServer == null) throw new IllegalStateException(
                "AcademyCraftServer has not been initialized."
        );
        return academyCraftServer;
    }

    @Override
    public void setAcademyCraftServer(AcademyCraftServer academyCraftServer) {
        this.academyCraftServer = academyCraftServer;
    }

    @Override
    public MinecraftServer getMinecraftServer() {
        return MinecraftServer.class.cast(this);
    }
}
