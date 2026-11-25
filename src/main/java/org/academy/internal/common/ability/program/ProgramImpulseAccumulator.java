package org.academy.internal.common.ability.program;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.ability.aeromanip.AeromanipImpulse;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Retains a slice's unclamped total so successive opposite impulses can cancel. */
public final class ProgramImpulseAccumulator {
    private final Map<UUID, Applied> accumulated = new HashMap<>();
    private long sliceTick = Long.MIN_VALUE;

    public ProgramActionTransaction.Undo add(ServerPlayer caster, Entity target, Vec3 amount, double maximumSpeed) {
        var tick = caster.level().getGameTime();
        if (tick != sliceTick) {
            accumulated.clear();
            sliceTick = tick;
        }
        var id = target.getUUID();
        var previousVelocity = target.getDeltaMovement();
        var previous = accumulated.get(id);
        var unclamped = previous != null && previous.velocity().equals(previousVelocity)
                ? previous.unclamped().add(amount) : previousVelocity.add(amount);
        if (!AeromanipImpulse.apply(caster, target, unclamped.subtract(previousVelocity), maximumSpeed)) {
            throw new IllegalArgumentException("Entity rejected the signed impulse");
        }
        var now = new Applied(unclamped, target.getDeltaMovement());
        accumulated.put(id, now);
        target.hurtMarked = true;
        return () -> {
            if (sliceTick != tick || accumulated.get(id) != now || !target.isAlive()
                    || !target.getDeltaMovement().equals(now.velocity())) return;
            if (previous == null) accumulated.remove(id);
            else accumulated.put(id, previous);
            org.academy.internal.common.entitycontrol.EntityMotionGuard.runWithMotionSource(caster,
                    () -> target.setDeltaMovement(previousVelocity));
        };
    }

    private record Applied(Vec3 unclamped, Vec3 velocity) {}
}
