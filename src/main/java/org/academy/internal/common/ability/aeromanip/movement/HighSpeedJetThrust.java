package org.academy.internal.common.ability.aeromanip.movement;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.academy.AcademyCraft;
import org.academy.internal.common.ability.accelerator.reflection.compat.VectorProjectileStateAdapter;
import org.academy.internal.common.ability.aeromanip.targeting.AeromanipTargeting;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;

import java.util.IdentityHashMap;
import java.util.Map;

/** Combine simultaneous nozzle impulses before limiting velocity or sending motion packets. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class HighSpeedJetThrust {
    private static final Map<ServerLevel, Map<Entity, Pending>> PENDING = new IdentityHashMap<>();

    private HighSpeedJetThrust() {}

    public static void push(ServerPlayer owner, Entity target, Vec3 direction, double acceleration) {
        if (target.level() != owner.level() || !EntityMotionGuard.canApplyMotionFrom(owner, target)) return;
        var pending = PENDING.computeIfAbsent(owner.level(), ignored -> new IdentityHashMap<>())
                .computeIfAbsent(target, ignored -> new Pending(owner, new Thrust()));
        pending.thrust.add(direction, acceleration);
    }

    @SubscribeEvent
    public static void afterEntities(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var targets = PENDING.remove(level);
        if (targets == null) return;
        targets.forEach((target, pending) -> {
            var thrust = pending.thrust;
            if (!target.isAlive() || target.level() != level || pending.owner.level() != level
                    || thrust.delta.lengthSqr() <= 1.0e-8) return;
            EntityMotionGuard.runWithMotionSource(pending.owner, () -> {
                var limit = thrust.speedLimit();
                AeromanipTargeting.accelerateAlong(target, thrust.delta, thrust.delta.length(), limit, limit);
                if (target instanceof Projectile projectile) {
                    VectorProjectileStateAdapter.resumeFlight(projectile, projectile.getDeltaMovement());
                }
                target.resetFallDistance();
            });
        });
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        PENDING.clear();
    }

    private record Pending(ServerPlayer owner, Thrust thrust) {}

    static final class Thrust {
        private int count;
        Vec3 delta = Vec3.ZERO;

        void add(Vec3 direction, double acceleration) {
            delta = delta.add(direction.scale(acceleration));
            count++;
        }

        double speedLimit() {
            return 6.0 * Math.min(32, count);
        }
    }
}
