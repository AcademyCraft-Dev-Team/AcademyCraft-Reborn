package org.academy.internal.common.ability.program;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.program.ProgramActionTransaction;
import org.academy.api.server.ability.aeromanip.AeromanipImpulse;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;

public final class ProgramImpulseAccumulator {
    private final Map<UUID, Applied> accumulated = new HashMap<>();
    private long sliceTick = Long.MIN_VALUE;

    public ProgramActionTransaction.Undo add(ServerPlayer caster, Entity target, Vec3 amount, double maximumSpeed) {
        return add(caster, target, amount, maximumSpeed, null);
    }

    public ProgramActionTransaction.Undo add(ServerPlayer caster, Entity target, Vec3 amount, double maximumSpeed,
                                             @Nullable ProgramProjection projection) {
        var tick = caster.level().getGameTime();
        beginSlice(tick);
        var id = target.getUUID();
        var previousVelocity = target.getDeltaMovement();
        var previous = accumulated.get(id);
        var unclamped = previous != null && previous.velocity().equals(previousVelocity)
                ? previous.unclamped().add(amount) : previousVelocity.add(amount);
        var delta = unclamped.subtract(previousVelocity);
        boolean applied = projection == null ? AeromanipImpulse.apply(caster, target, delta, maximumSpeed)
                : AeromanipImpulse.applyProjected(caster, target, delta, maximumSpeed, projection);
        if (!applied) {
            throw new IllegalArgumentException("Entity rejected the signed impulse");
        }
        var now = new Applied(unclamped, target.getDeltaMovement());
        accumulated.put(id, now);
        target.syncVelocity = true;
        return () -> {
            if (sliceTick != tick || accumulated.get(id) != now || !target.isAlive()
                    || !target.getDeltaMovement().equals(now.velocity())) return;
            if (previous == null) accumulated.remove(id);
            else accumulated.put(id, previous);
            EntityMotionGuard.runWithMotionSource(caster,
                    () -> target.setDeltaMovement(previousVelocity));
        };
    }

    public ProgramActionTransaction.Undo addStructure(long tick, UUID runtimeId, Vec3 velocity, Vec3 amount,
                                                      double maximumSpeed, BiFunction<Vec3, Vec3, Optional<Vec3>> changeVelocity) {
        beginSlice(tick);
        var previous = accumulated.get(runtimeId);
        var unclamped = previous != null && previous.velocity().equals(velocity)
                ? previous.unclamped().add(amount) : velocity.add(amount);
        var bounded = unclamped.lengthSqr() > maximumSpeed * maximumSpeed
                ? unclamped.normalize().scale(maximumSpeed) : unclamped;
        var actual = changeVelocity.apply(velocity, bounded)
                .orElseThrow(() -> new IllegalArgumentException("Structure rejected the signed impulse"));
        var now = new Applied(unclamped, actual);
        accumulated.put(runtimeId, now);
        return () -> {
            if (sliceTick != tick || accumulated.get(runtimeId) != now
                    || changeVelocity.apply(actual, velocity).isEmpty()) return;
            if (previous == null) accumulated.remove(runtimeId);
            else accumulated.put(runtimeId, previous);
        };
    }

    private void beginSlice(long tick) {
        if (tick != sliceTick) {
            accumulated.clear();
            sliceTick = tick;
        }
    }

    private record Applied(Vec3 unclamped, Vec3 velocity) {
    }
}
