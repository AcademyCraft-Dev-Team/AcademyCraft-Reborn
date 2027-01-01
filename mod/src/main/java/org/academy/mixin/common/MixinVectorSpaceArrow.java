package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.common.ability.accelerator.space.VectorFlightGate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Collection;

@Mixin(AbstractArrow.class)
public abstract class MixinVectorSpaceArrow {
    @Shadow
    protected abstract Collection<EntityHitResult> findHitEntities(Vec3 from, Vec3 to);

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;clipIncludingBorder(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"))
    private BlockHitResult academy$routeArrow(Level level, ClipContext context, Operation<BlockHitResult> original,
                                              @Share("spaceFlight") LocalRef<VectorFlightGate.Flight> shared) {
        var hit = original.call(level, context);
        var arrow = AbstractArrow.class.cast(this);
        var flight = VectorFlightGate.cross(arrow, hit, context.getTo().subtract(context.getFrom()),
                point -> findHitEntities(context.getFrom(), point).isEmpty());
        if (flight == null) return hit;
        shared.set(flight);
        return original.call(level, new ClipContext(arrow.position(), arrow.position().add(flight.remainder()),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, arrow));
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void academy$afterSpaceArrow(CallbackInfo ignoredCi,
                                         @Share("spaceFlight") LocalRef<VectorFlightGate.Flight> shared) {
        if (shared.get() != null) shared.get().finish();
    }
}
