package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.raid.Raids;
import net.minecraft.world.level.BlockEventData;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.ticks.LevelTicks;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.server.time.TemporalDimensionClock;
import org.academy.internal.server.time.TemporalEntityTracking;
import org.academy.internal.server.time.TemporalRuntime;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.function.BiConsumer;

@Mixin(value = ServerLevel.class, priority = 1900)
public abstract class MixinServerLevelTemporalScaling {
    @Unique
    private static TemporalRuntime.@Nullable EntityTickHook academy$entityTickHook;

    @Shadow
    protected abstract void tickTime();

    @Shadow @Final private boolean tickTime;
    @Shadow @Final private ServerLevelData serverLevelData;

    @Shadow
    @Final
    private List<BlockEventData> blockEventsToReschedule;

    @Inject(method = "<init>", at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER,
            target = "Lnet/minecraft/server/level/ServerLevel;chunkSource:Lnet/minecraft/server/level/ServerChunkCache;"))
    private void academy$loadDimensionTime(CallbackInfo ignoredCi) {
        if (serverLevelData instanceof TemporalDimensionClock.DerivedData derived) {
            derived.academy$attachDimensionClock(TemporalDimensionClock.load(
                    ServerLevel.class.cast(this), serverLevelData.getGameTime()));
        }
    }

    @Inject(method = "tickNonPassenger", at = @At("HEAD"), cancellable = true)
    private void academy$dispatchScaledEntityTicks(
            Entity entity,
            CallbackInfo ci
    ) {
        var level = ServerLevel.class.cast(this);
        var context = (MinecraftServerContext) level.getServer();
        if (!context.hasAcademyCraftServer()) return;
        var runtime = (TemporalRuntime) context.getAcademyCraftServer()
                .getTemporalService();
        var hook = academy$entityTickHook;
        if (hook == null) academy$entityTickHook = hook = TemporalRuntime.linkEntityTickHook();
        if (hook.dispatch(runtime, level, entity)) ci.cancel();
    }

    @Inject(method = "tickPassenger", at = @At("HEAD"), cancellable = true)
    private void academy$pausePassenger(Entity vehicle, Entity passenger, CallbackInfo ci) {
        if (!passenger.isRemoved() && passenger.getVehicle() == vehicle
                && TemporalEntityTracking.pausePassenger(passenger)) ci.cancel();
    }

    @Inject(method = "tickTime", at = @At("HEAD"), cancellable = true)
    private void academy$dispatchScaledLevelClock(CallbackInfo ci) {
        var level = ServerLevel.class.cast(this);
        var context = (MinecraftServerContext) level.getServer();
        if (!context.hasAcademyCraftServer()) return;
        var runtime = (TemporalRuntime) context.getAcademyCraftServer()
                .getTemporalService();
        if (runtime.dispatchLevelClockTicks(level, this::tickTime)) ci.cancel();
    }

    @WrapOperation(method = "tickTime", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/GameRules;getBoolean(Lnet/minecraft/world/level/GameRules$Key;)Z"))
    private boolean academy$useSharedDaylightClock(GameRules rules, GameRules.Key<GameRules.BooleanValue> key,
                                                   Operation<Boolean> original) {
        var level = ServerLevel.class.cast(this);
        if (key == GameRules.RULE_DAYLIGHT && ((MinecraftServerContext) level.getServer()).hasAcademyCraftServer()) return false;
        return original.call(rules, key);
    }

    @Inject(method = "tickTime", at = @At("TAIL"))
    private void academy$advanceDerivedDimensionTime(CallbackInfo ignoredCi) {
        if (!tickTime && serverLevelData instanceof TemporalDimensionClock.DerivedData) {
            serverLevelData.setGameTime(serverLevelData.getGameTime() + 1);
        }
    }

    @Redirect(
            method = "tick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/border/WorldBorder;tick()V"
            )
    )
    private void academy$dispatchWorldBorderTicks(WorldBorder border) {
        var level = ServerLevel.class.cast(this);
        var context = (MinecraftServerContext) level.getServer();
        if (!context.hasAcademyCraftServer()) {
            border.tick();
            return;
        }
        ((TemporalDimensionClock.Border) border).academy$enableLogicalClock();
        ((TemporalRuntime) context.getAcademyCraftServer().getTemporalService())
                .dispatchWorldBorderTicks(level, border::tick);
    }

    @Redirect(
            method = "tick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerLevel;advanceWeatherCycle()V"
            )
    )
    private void academy$dispatchWeatherTicks(ServerLevel level) {
        var context = (MinecraftServerContext) level.getServer();
        if (!context.hasAcademyCraftServer()) {
            level.advanceWeatherCycle();
            return;
        }
        ((TemporalRuntime) context.getAcademyCraftServer().getTemporalService())
                .dispatchWeatherTicks(
                        level,
                        level::advanceWeatherCycle
                );
    }

    @Redirect(
            method = "tick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/raid/Raids;tick()V"
            )
    )
    private void academy$dispatchRaidTicks(Raids raids) {
        var level = ServerLevel.class.cast(this);
        var context = (MinecraftServerContext) level.getServer();
        if (!context.hasAcademyCraftServer()) {
            raids.tick();
            return;
        }
        ((TemporalRuntime) context.getAcademyCraftServer().getTemporalService())
                .dispatchRaidTicks(level, raids::tick);
    }

    @Redirect(
            method = "tick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/dimension/end/EndDragonFight;tick()V"
            )
    )
    private void academy$dispatchDragonFightTicks(EndDragonFight fight) {
        var level = ServerLevel.class.cast(this);
        var context = (MinecraftServerContext) level.getServer();
        if (!context.hasAcademyCraftServer()) {
            fight.tick();
            return;
        }
        ((TemporalRuntime) context.getAcademyCraftServer().getTemporalService())
                .dispatchDragonFightTicks(level, fight::tick);
    }

    @Inject(
            method = "tickCustomSpawners",
            at = @At("HEAD"),
            cancellable = true
    )
    private void academy$dispatchCustomSpawnerTicks(
            boolean spawnEnemies,
            boolean spawnFriendlies,
            CallbackInfo ci
    ) {
        var level = ServerLevel.class.cast(this);
        var context = (MinecraftServerContext) level.getServer();
        if (!context.hasAcademyCraftServer()) return;
        var runtime = (TemporalRuntime) context.getAcademyCraftServer()
                .getTemporalService();
        if (runtime.dispatchCustomSpawnerTicks(
                level,
                () -> level.tickCustomSpawners(spawnEnemies, spawnFriendlies)
        )) {
            ci.cancel();
        }
    }

    @Inject(method = "doBlockEvent", at = @At("HEAD"), cancellable = true)
    private void academy$deferScaledBlockEvent(
            BlockEventData eventData,
            CallbackInfoReturnable<Boolean> cir
    ) {
        var level = ServerLevel.class.cast(this);
        var context = (MinecraftServerContext) level.getServer();
        if (!context.hasAcademyCraftServer()) return;
        var runtime = (TemporalRuntime) context.getAcademyCraftServer()
                .getTemporalService();
        if (runtime.deferBlockEvent(level, eventData)) {
            blockEventsToReschedule.add(eventData);
            cir.setReturnValue(false);
        }
    }

    @Redirect(
            method = "tick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/ticks/LevelTicks;tick(JILjava/util/function/BiConsumer;)V"
            )
    )
    private <T> void academy$dispatchScheduledTickQueue(
            LevelTicks<T> queue,
            long gameTime,
            int maxTicks,
            BiConsumer<BlockPos, T> callback
    ) {
        var level = ServerLevel.class.cast(this);
        var context = (MinecraftServerContext) level.getServer();
        if (!context.hasAcademyCraftServer()) {
            queue.tick(gameTime, maxTicks, callback);
            return;
        }
        ((TemporalRuntime) context.getAcademyCraftServer().getTemporalService())
                .dispatchScheduledQueue(
                        level,
                        queue,
                        gameTime,
                        maxTicks,
                        callback
                );
    }

    @WrapOperation(
            method = "tickChunk",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/state/BlockState;randomTick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V"
            )
    )
    private void academy$dispatchRandomBlockTick(
            BlockState state,
            ServerLevel level,
            BlockPos position,
            RandomSource random,
            Operation<Void> original
    ) {
        var context = (MinecraftServerContext) level.getServer();
        if (!context.hasAcademyCraftServer()) {
            original.call(state, level, position, random);
            return;
        }
        ((TemporalRuntime) context.getAcademyCraftServer().getTemporalService())
                .dispatchRandomBlockTick(state, level, position, random, original);
    }

    @WrapOperation(
            method = "tickChunk",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/material/FluidState;randomTick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V"
            )
    )
    private void academy$dispatchRandomFluidTick(
            FluidState state,
            Level level,
            BlockPos position,
            RandomSource random,
            Operation<Void> original
    ) {
        if (!(level instanceof ServerLevel serverLevel)
                || !(serverLevel.getServer() instanceof MinecraftServerContext context) || !context.hasAcademyCraftServer()) {
            original.call(state, level, position, random);
            return;
        }
        ((TemporalRuntime) context.getAcademyCraftServer().getTemporalService())
                .dispatchRandomFluidTick(state, serverLevel, position, random, original);
    }

    @Redirect(
            method = "tickChunk",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerLevel;tickPrecipitation(Lnet/minecraft/core/BlockPos;)V"
            )
    )
    private void academy$dispatchPrecipitationTicks(
            ServerLevel level,
            BlockPos position
    ) {
        var context = (MinecraftServerContext) level.getServer();
        if (!context.hasAcademyCraftServer()) {
            level.tickPrecipitation(position);
            return;
        }
        ((TemporalRuntime) context.getAcademyCraftServer().getTemporalService())
                .dispatchPrecipitationTicks(
                        level,
                        position,
                        () -> level.tickPrecipitation(position)
                );
    }

    @WrapOperation(method = "tickChunk", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/util/RandomSource;nextInt(I)I"))
    private int academy$sampleThunder(RandomSource random, int bound, Operation<Integer> original, LevelChunk chunk, int ignoredSpeed) {
        var level = ServerLevel.class.cast(this);
        var context = (MinecraftServerContext) level.getServer();
        if (!context.hasAcademyCraftServer()) return original.call(random, bound);
        var runtime = (TemporalRuntime) context.getAcademyCraftServer().getTemporalService();
        var center = chunk.getPos().getMiddleBlockPosition(level.getSeaLevel());
        int attempts = runtime.thunderAttempts(level, center);
        for (int i = 0; i < attempts; i++) {
            if (original.call(random, bound) == 0) return 0;
        }
        return 1;
    }
}
