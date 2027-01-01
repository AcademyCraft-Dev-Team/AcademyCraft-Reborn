package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.authlib.GameProfile;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.client.ability.InputSovereignty;
import org.academy.internal.client.ability.VectorReflectionClientRuntime;
import org.academy.internal.client.sublevel.SubLevelClientState;
import org.academy.internal.client.time.TemporalClientRuntime;
import org.academy.internal.common.ability.accelerator.reflection.VectorHealthSnapshot;
import org.academy.internal.common.entitycontrol.ImagineBreakerHealthAccess;
import org.academy.internal.common.erosion.ErodedBlocks;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LocalPlayer.class)
public abstract class MixinLocalPlayer extends AbstractClientPlayer implements ImagineBreakerHealthAccess, VectorHealthSnapshot.Receiver {
    protected MixinLocalPlayer(ClientLevel level, GameProfile gameProfile) {
        super(level, gameProfile);
    }

    @Override
    public VectorHealthSnapshot.@Nullable Session academy$vectorSession() {
        var player = LocalPlayer.class.cast(this);
        return (Object) player.connection instanceof VectorHealthSnapshot.Session session ? session : null;
    }

    @Inject(method = "aiStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/ClientInput;tick()V"))
    private void academy$stepProbe(CallbackInfo ignoredCi) {
        InputSovereignty.stepped(LocalPlayer.class.cast(this));
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void academy$recoverTick(CallbackInfo ignoredCi) {
        InputSovereignty.recover(LocalPlayer.class.cast(this), this::academy$baseStep);
    }

    @Inject(method = "sendChanges", at = @At("HEAD"))
    private void academy$recoverBeforeSend(CallbackInfo ignoredCi) {
        InputSovereignty.recover(LocalPlayer.class.cast(this), this::academy$baseStep);
    }

    @Unique
    private void academy$baseStep() {
        super.aiStep();
    }

    @WrapOperation(method = "aiStep", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/client/ClientHooks;onMovementInputUpdate(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/client/player/ClientInput;)V"))
    private void academy$guardMovementInput(Player player, ClientInput input, Operation<Void> original) {
        TemporalClientRuntime.guardMovementUpdate(input, TemporalClientRuntime.isExternallyImmune(player),
                () -> original.call(player, input));
    }

    @Inject(method = "raycastHitResult", at = @At("RETURN"), cancellable = true)
    private void academy$pickBoreWall(float partial, Entity camera, CallbackInfoReturnable<HitResult> result) {
        if (camera != this || !isShiftKeyDown() || isSpectator() || result.getReturnValue().getType() != HitResult.Type.MISS)
            return;
        var eye = getEyePosition(partial);
        var feet = getPosition(partial);
        for (var pos = BlockPos.containing(eye); pos.getY() >= Mth.floor(feet.y); pos = pos.below()) {
            var cell = ErodedBlocks.at(level(), pos);
            if (cell == null || cell.state() != level().getBlockState(pos)) continue;
            var origin = Vec3.atLowerCornerOf(pos);
            var local = cell.solid().shape().closestPointTo(eye.subtract(origin));
            if (local.isEmpty()) continue;
            var hit = local.get().add(origin);
            if (eye.distanceToSqr(hit) > blockInteractionRange() * blockInteractionRange()) continue;
            var normal = eye.subtract(hit);
            result.setReturnValue(new BlockHitResult(hit, Direction.getApproximateNearest(normal.x, normal.y, normal.z), pos, false));
            return;
        }
    }

    @Override
    public void imaginebreaker(float amount) {
        VectorReflectionClientRuntime.imaginebreaker(LocalPlayer.class.cast(this), amount);
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void academy$carrySubLevelSupportBeforeMovement(CallbackInfo ignoredCi) {
        var player = LocalPlayer.class.cast(this);
        if (!TemporalClientRuntime.isPlayerSimulationPaused(player)) SubLevelClientState.carryLocalPlayer(player);
    }
}
