package org.academy.internal.common.ability.accelerator.space;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.vector.EffectOperation;
import org.academy.api.server.ability.AbilityActorContext;
import org.academy.api.server.ability.AbilityExecutionHandle;
import org.academy.api.server.ability.accelerator.VectorSpaceEffects;
import org.academy.api.server.ability.vector.VectorOperationService;
import org.academy.internal.common.ability.accelerator.reflection.compat.VectorAttackAttributionResolver;
import org.academy.internal.common.ability.accelerator.reflection.compat.VectorProjectileRedirects;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.server.time.TemporalEntityTracking;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Runs inside the native flight step, before its collision event or damage has been dispatched. */
public final class VectorFlightGate implements AbilityExecutionHandle {
    private static final Map<LivingEntity, List<VectorFlightGate>> ACTIVE = new IdentityHashMap<>();
    private static final Map<Projectile, Integer> CROSSED = new IdentityHashMap<>();
    private static final double EPSILON = 1.0e-9;
    private final LivingEntity owner;
    private final ServerLevel level;
    private final Vec3 entry;
    private final @Nullable Vec3 incoming;
    private final Vec3 exit;
    private final Vec3 outgoing;
    private final Consumer<Projectile> callback;
    private final Set<UUID> passed = new HashSet<>();
    private final int created;
    private boolean closed;

    private VectorFlightGate(AbilityActorContext actor, Vec3 entry, @Nullable Vec3 incoming, Vec3 exit,
                             Vec3 outgoing, Consumer<Projectile> callback) {
        this.owner = actor.subject();
        this.level = actor.level();
        this.entry = entry;
        this.incoming = incoming;
        this.exit = exit;
        this.outgoing = outgoing;
        this.callback = callback;
        this.created = level.getServer().getTickCount();
    }

    static VectorFlightGate open(AbilityActorContext actor, Vec3 entry, @Nullable Vec3 incoming,
                                 Vec3 exit, Vec3 outgoing, Consumer<Projectile> callback) {
        if (callback == null) throw new IllegalArgumentException("Missing crossing listener");
        var gates = ACTIVE.computeIfAbsent(actor.subject(), _ -> new ArrayList<>(2));
        gates.removeIf(gate -> !gate.valid());
        for (var gate : gates) {
            if ((incoming == null) == (gate.incoming == null)) throw new IllegalStateException("Gate already active");
        }
        var gate = new VectorFlightGate(actor, entry, incoming, exit, outgoing, callback);
        gates.add(gate);
        return gate;
    }

    private boolean valid() {
        return !closed && level.getServer().getTickCount() - created < (incoming == null ? 160 : 200)
                && passed.size() < (incoming == null ? 1 : 3) && VectorSpaceRuntime.live(owner, level)
                && level.hasChunkAt(BlockPos.containing(entry)) && level.hasChunkAt(BlockPos.containing(exit));
    }

    @Override public boolean tick() {
        if (valid()) return true;
        stop();
        return false;
    }

    @Override public void stop() {
        if (closed) return;
        closed = true;
        var gates = ACTIVE.get(owner);
        if (gates != null && gates.remove(this) && gates.isEmpty()) ACTIVE.remove(owner);
    }

    static void closeFor(LivingEntity actor) {
        var gates = ACTIVE.remove(actor);
        if (gates != null) gates.forEach(gate -> gate.closed = true);
    }

    static void prune(MinecraftServer server) {
        ACTIVE.values().removeIf(gates -> {
            gates.removeIf(gate -> gate.level.getServer() == server && !gate.valid());
            return gates.isEmpty();
        });
        CROSSED.entrySet().removeIf(e -> e.getKey().level().getServer() == server
                && e.getValue() != server.getTickCount());
    }

    static void clear(MinecraftServer server) {
        for (var owner : List.copyOf(ACTIVE.keySet())) {
            if (owner.level().getServer() == server) closeFor(owner);
        }
        CROSSED.keySet().removeIf(p -> p.level().getServer() == server);
    }

    /** Fraction of a single segment at which the shot enters the gate, or infinity on a miss. */
    static double intersection(Vec3 start, Vec3 motion, Vec3 center, @Nullable Vec3 incoming) {
        var relative = start.subtract(center);
        double t;
        if (incoming != null) {
            double advance = motion.dot(incoming);
            double distance = -relative.dot(incoming);
            if (advance <= EPSILON || distance < 0) return Double.POSITIVE_INFINITY;
            t = distance / advance;
            if (t > 1 || relative.add(motion.scale(t)).lengthSqr() > 1.5 * 1.5) return Double.POSITIVE_INFINITY;
        } else {
            double lengthSquared = motion.lengthSqr();
            if (lengthSquared <= EPSILON) return Double.POSITIVE_INFINITY;
            double c = relative.lengthSqr() - 1;
            if (c <= 0) return 0;
            double b = relative.dot(motion);
            double discriminant = b * b - lengthSquared * c;
            if (b >= 0 || discriminant < 0) return Double.POSITIVE_INFINITY;
            t = c / (-b + Math.sqrt(discriminant));
        }
        return t >= 0 && t <= 1 ? t : Double.POSITIVE_INFINITY;
    }

    /** Only reposition a shot if its unmodified path actually reaches the first gate. */
    public static @Nullable Flight cross(Projectile shot, HitResult original, @Nullable Vec3 arrowStep,
                                         @Nullable Predicate<Vec3> clear) {
        if (!(shot.level() instanceof ServerLevel level) || ACTIVE.isEmpty() || shot.isRemoved()
                || !(shot.getOwner() instanceof LivingEntity owner)) return null;
        var gates = ACTIVE.get(owner);
        if (gates == null || CROSSED.getOrDefault(shot, -1) == level.getServer().getTickCount()) return null;
        var start = shot.position();
        var velocity = shot.getDeltaMovement();
        // An arrow caches the segment before applying water drag, unlike thrown projectiles.
        var motion = arrowStep == null ? TemporalEntityTracking.clipMotion(shot, velocity) : arrowStep;
        if (!Double.isFinite(velocity.lengthSqr()) || velocity.lengthSqr() > 128 * 128
                || velocity.lengthSqr() <= EPSILON || !Double.isFinite(motion.lengthSqr())
                || motion.lengthSqr() > 128 * 128 || motion.lengthSqr() <= EPSILON) return null;
        VectorFlightGate selected = null;
        double first = Double.POSITIVE_INFINITY;
        for (var gate : gates) {
            if (gate.level != level || !gate.valid() || gate.passed.contains(shot.getUUID())) continue;
            double fraction = intersection(start, motion, gate.entry, gate.incoming);
            if (fraction < first) {
                first = fraction;
                selected = gate;
            }
        }
        if (selected == null) return null;
        var point = start.add(motion.scale(first));
        if (original.getType() != HitResult.Type.MISS
                && original.getLocation().distanceToSqr(start) <= point.distanceToSqr(start) + EPSILON) return null;
        if (clear != null && !clear.test(point)) return null;
        return selected.route(shot, point, velocity, motion.length() * (1 - first));
    }

    private @Nullable Flight route(Projectile shot, Vec3 point, Vec3 velocity, double distance) {
        if (shot.isRemoved() || shot.isPassenger() || shot.isVehicle() || shot.getOwner() != owner
                || VectorProjectileRedirects.isRedirected(shot)
                || !owner.getUUID().equals(VectorAttackAttributionResolver.originalProjectileOwnerId(shot))
                || EntityMotionGuard.wouldBlockTeleportFrom(owner, shot)) return null;
        var descriptor = VectorOperationService.describe(shot);
        // Only the native movement protocols hooked below can preserve sub-tick collision. A
        // generic takeover would mark the shot reflected and reset arrow lifetime and pierce data.
        if (!descriptor.providerId().equals(AcademyCraft.academy("standard_projectile"))
                || !descriptor.supports(EffectOperation.REDIRECT_EXISTING)) return null;
        var path = incoming == null ? new VectorSpaceEffects.Path(point, outgoing.scale(velocity.length()))
                : VectorSpaceEffects.transformPath(entry, incoming, exit, outgoing, point, velocity);
        var destination = path.position();
        var remainder = path.velocity().scale(distance / velocity.length());
        var box = shot.getBoundingBox().move(destination.subtract(shot.position()));
        if (!VectorSpaceRuntime.loaded(level, box.expandTowards(remainder))
                || !VectorSpaceRuntime.permitted(level, owner, point)
                || !VectorSpaceRuntime.permitted(level, owner, destination)
                || !level.noCollision(shot, box)) return null;
        var old = shot.position();
        boolean moved = EntityMotionGuard.callWithMotionSource(owner, () -> {
            if (EntityMotionGuard.shouldBlockTeleport(shot, destination) || EntityMotionGuard.shouldBlockVelocity(shot)) {
                return false;
            }
            shot.setPos(destination);
            if (shot.position().distanceToSqr(destination) > EPSILON) return false;
            shot.setDeltaMovement(path.velocity());
            if (shot.getDeltaMovement().distanceToSqr(path.velocity()) > EPSILON) {
                shot.setPos(old);
                return false;
            }
            return true;
        });
        if (!moved) return null;
        // Never sweep through unrelated blocks between the two planes.
        shot.setOldPosAndRot();
        shot.needsSync = true;
        shot.syncPosition = true;
        shot.hurtMarked = true;
        CROSSED.put(shot, level.getServer().getTickCount());
        passed.add(shot.getUUID());
        return new Flight(shot, TemporalEntityTracking.clipMotion(shot, remainder), this);
    }

    /** The remaining path is shorter than one full tick. Damage and next tick still use full speed. */
    public record Flight(Projectile shot, Vec3 remainder, VectorFlightGate gate) {
        public HitResult trace(Supplier<HitResult> nativeTrace) {
            var full = shot.getDeltaMovement();
            try {
                shot.setDeltaMovement(remainder);
                return nativeTrace.get();
            } finally {
                shot.setDeltaMovement(full);
            }
        }

        public void finish() {
            if (gate.closed) return;
            try {
                gate.callback.accept(shot);
            } catch (RuntimeException failure) {
                gate.stop();
                AcademyCraft.LOGGER.warn("Closing failed projectile gate for {}", shot.getUUID(), failure);
            }
        }
    }
}
