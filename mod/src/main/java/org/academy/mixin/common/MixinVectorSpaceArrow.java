package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.common.ability.accelerator.space.VectorFlightGate;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

@Mixin(AbstractArrow.class)
public abstract class MixinVectorSpaceArrow {
    @Shadow protected abstract @Nullable EntityHitResult findHitEntity(Vec3 from, Vec3 to);

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;clip(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"))
    private BlockHitResult academy$routeArrow(Level level, ClipContext context, Operation<BlockHitResult> original,
                                              @Share("spaceFlight") LocalRef<VectorFlightGate.Flight> shared,
                                              @Share("spaceEnd") LocalRef<Vec3> end) {
        var hit = original.call(level, context);
        var arrow = AbstractArrow.class.cast(this);
        var flight = VectorFlightGate.cross(arrow, hit, context.getTo().subtract(context.getFrom()),
                point -> findHitEntity(context.getFrom(), point) == null);
        if (flight == null) return hit;
        shared.set(flight);
        var routed = original.call(level, new ClipContext(arrow.position(), arrow.position().add(flight.remainder()),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, arrow));
        end.set(routed.getLocation());
        return routed;
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/projectile/AbstractArrow;findHitEntity(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/EntityHitResult;"))
    private @Nullable EntityHitResult academy$traceRoutedArrow(AbstractArrow arrow, Vec3 from, Vec3 to,
                                                               Operation<@Nullable EntityHitResult> original,
                                                               @Share("spaceEnd") LocalRef<Vec3> end) {
        return end.get() == null ? original.call(arrow, from, to) : original.call(arrow, arrow.position(), end.get());
    }

    @ModifyArgs(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/projectile/AbstractArrow;setPos(DDD)V"))
    private void academy$remainingMotion(Args args, @Share("spaceFlight") LocalRef<VectorFlightGate.Flight> shared) {
        if (shared.get() == null) return;
        var target = shared.get().moveTarget(args.get(0), args.get(1), args.get(2));
        args.setAll(target.x, target.y, target.z);
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void academy$afterSpaceArrow(CallbackInfo ignoredCi,
                                        @Share("spaceFlight") LocalRef<VectorFlightGate.Flight> shared) {
        if (shared.get() != null) shared.get().finish();
    }
}
