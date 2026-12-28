package org.academy.api.server.ability.accelerator;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.ability.AbilityActorContext;
import org.academy.api.server.ability.AbilityExecutionHandle;
import org.academy.api.server.ability.program.PrecisionOperationAreas;
import org.academy.api.server.ability.program.PrecisionTarget;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramNodeCatalog;
import org.academy.internal.common.ability.accelerator.space.VectorSpaceRuntime;
import org.academy.internal.common.ability.program.OwnedProjectileLaunches;
import org.jspecify.annotations.Nullable;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Server-thread spatial effects for authorized casts. The player, program or NPC entry point
 * owns learning checks and CP. Tick returned handles once per physical server tick and stop
 * them when authorization is lost. Flight callbacks run at the end of the actual projectile step.
 */
public final class VectorSpaceEffects {
    private VectorSpaceEffects() {}

    public enum TranslationReason { OK, INVALID_TARGET, INVALID_OFFSET, OUT_OF_RANGE, BLOCKED, PROTECTED, UNLOADED, IMMUNE }

    /** Only this checked policy replaces manual acquisition distance. Displacement limits are unchanged. */
    public record PrecisionTranslation(ServerPlayer caster, boolean preview, Predicate<Vec3> additional)
            implements Predicate<Vec3> {
        @Override public boolean test(Vec3 point) {
            var binding = PrecisionTarget.current(caster);
            if (binding != null) return binding.permits(point) && additional.test(point);
            var category = AcceleratorProgramNodeCatalog.ACCELERATOR;
            return PrecisionOperationAreas.permits(caster, category, PrecisionOperationAreas.Use.ACTION, point)
                    && (!preview || PrecisionOperationAreas.permits(caster, category, PrecisionOperationAreas.Use.QUERY, point))
                    && additional.test(point);
        }
    }

    /** Expected (preview) or actual (execution) feet/cell center. Failures disclose no destination. */
    public record Translation(TranslationReason reason, Vec3 destination) {
        public boolean success() { return reason == TranslationReason.OK; }
    }

    /**
     * Check a world-relative translation without reserving control, loading chunks or spending CP.
     * Self: up to 16 blocks. Hostile non-player mob: up to 4, with continuous clearance and footing.
     * The additional server policy must admit both endpoints; it cannot override built-in protection.
     */
    public static Translation previewTranslation(AbilityActorContext actor, LivingEntity target, Vec3 offset,
                                                 Predicate<Vec3> allowed) {
        return VectorSpaceRuntime.translation(actor, target, offset, allowed, false);
    }

    /** Recheck and apply a same-level translation immediately, without consuming or creating a sample. */
    public static Translation translate(AbilityActorContext actor, LivingEntity target, Vec3 offset,
                                        Predicate<Vec3> allowed) {
        return VectorSpaceRuntime.translation(actor, target, offset, allowed, true);
    }

    /**
     * Check a selected cell and all linked parts. Every source and destination center must be
     * admitted. The world-relative offset must be integral, nonzero and at most 16 blocks long.
     */
    public static Translation previewTranslation(AbilityActorContext actor, BlockPos source, Vec3 offset,
                                                 Predicate<Vec3> allowed) {
        return VectorSpaceRuntime.translation(actor, source, offset, allowed, false);
    }

    /** Recheck the entire selection and move it atomically. A preview grants no editing authority. */
    public static Translation translate(AbilityActorContext actor, BlockPos source, Vec3 offset,
                                        Predicate<Vec3> allowed) {
        return VectorSpaceRuntime.translation(actor, source, offset, allowed, true);
    }

    /** Feet coordinates for entities, cell centers for blocks. Only pearls have an id. */
    public record Displacement(Vec3 from, Vec3 to, String source, @Nullable UUID projectile) {
        public Displacement {
            requireFinite(from);
            requireFinite(to);
            if (source == null || !switch (source) {
                case "pearl" -> projectile != null;
                case "chorus", "enderman", "academy", "block" -> projectile == null;
                default -> false;
            }) throw new IllegalArgumentException("Invalid displacement source");
        }

        public Vec3 offset() {
            var delta = to.subtract(from);
            requireFinite(delta);
            return delta.lengthSqr() > 16 * 16 ? delta.scale(16 / delta.length()) : delta;
        }

        /** Nearest whole-cell translation within the same 16-block sphere. Zero cannot move a block. */
        public BlockPos blockOffset() {
            var v = offset();
            var best = BlockPos.ZERO;
            double error = Double.POSITIVE_INFINITY;
            // Rounding all three axes independently can push a diagonal beyond the range limit.
            for (int mask = 7; mask >= 0; mask--) {
                int x = grid(v.x, (mask & 1) != 0);
                int y = grid(v.y, (mask & 2) != 0);
                int z = grid(v.z, (mask & 4) != 0);
                if (x * x + y * y + z * z > 16 * 16) continue;
                double distance = v.distanceToSqr(x, y, z);
                if (distance < error) {
                    best = new BlockPos(x, y, z);
                    error = distance;
                }
            }
            return best;
        }

        private static int grid(double value, boolean outward) {
            var magnitude = Math.abs(value);
            return (int) Math.copySign(outward ? Math.ceil(magnitude) : Math.floor(magnitude), value);
        }
    }

    /** Listen synchronously after a verified same-level teleport, before a pearl is discarded. */
    public static AutoCloseable watch(LivingEntity subject, Consumer<Displacement> listener) {
        return watch(subject, subject, listener);
    }

    /** Listen to another subject within 24 blocks. Close the registration at the end of sampling. */
    public static AutoCloseable watch(LivingEntity observer, LivingEntity subject, Consumer<Displacement> listener) {
        return VectorSpaceRuntime.watch(observer, subject, listener);
    }

    /** Observe committed same-level spatial transfers of a visible terrain block, never ordinary edits. */
    public static AutoCloseable watchBlock(LivingEntity observer, BlockPos source, Consumer<Displacement> listener) {
        return VectorSpaceRuntime.watchBlock(observer, source, listener);
    }

    /**
     * Replay the original sample instance once, for its own observer, within 160 physical ticks.
     * A blocked destination returns false and leaves the sample available for another attempt.
     */
    public static boolean copy(AbilityActorContext actor, Displacement sample) {
        return VectorSpaceRuntime.copy(actor, sample);
    }

    /**
     * Consume the same one-use sample as {@link #copy} to translate a visible block and its linked
     * parts. The caller may further restrict every source and destination cell, never choose the offset.
     */
    public static boolean copyBlock(AbilityActorContext actor, Displacement sample, BlockPos source,
                                    Predicate<BlockPos> allowed) {
        return VectorSpaceRuntime.copyBlock(actor, sample, source, allowed);
    }

    /** Expected or committed native flight. Failures disclose neither the position nor the velocity. */
    public record ProjectileMove(boolean success, String reason, Vec3 position, Vec3 velocity) {}

    /** A live, controllable shot within 24 blocks, still owned by its original shooter. No sight ray. */
    public static boolean ownedProjectile(LivingEntity owner, Projectile shot) {
        return VectorSpaceRuntime.ownedProjectile(owner, shot);
    }

    /** Most recently launched shot that still passes {@link #ownedProjectile}. Does not arm the next shot. */
    public static Optional<Projectile> latestOwnedProjectile(LivingEntity owner) {
        return OwnedProjectileLaunches.latest(owner);
    }

    /**
     * Check a direct bend (no exit) or relay (visible exit within 16 blocks of the shot).
     * A bend needs a direction; a relay without one keeps the complete current velocity.
     */
    public static ProjectileMove previewProjectile(AbilityActorContext actor, Projectile shot,
                                                  @Nullable Vec3 exit, @Nullable Vec3 direction) {
        return VectorSpaceRuntime.projectile(actor, shot, exit, direction, false);
    }

    /** Recheck and write the original shot once per physical tick, shared with the flight gates. */
    public static ProjectileMove moveProjectile(AbilityActorContext actor, Projectile shot,
                                               @Nullable Vec3 exit, @Nullable Vec3 direction) {
        return VectorSpaceRuntime.projectile(actor, shot, exit, direction, true);
    }

    /** Redirect one of the actor's own supported shots as it enters a unit sphere, for up to 8 s. */
    public static AbilityExecutionHandle bend(AbilityActorContext actor, Vec3 point, Vec3 direction,
                                                Consumer<Projectile> onSuccess) {
        return VectorSpaceRuntime.bend(actor, point, unit(direction), onSuccess);
    }

    /**
     * Relay up to three distinct shots in 10 s. Both directions describe flight, so an incoming
     * arrow travelling north uses (0,0,-1). Only front-to-back crossings are accepted.
     */
    public static AbilityExecutionHandle relay(AbilityActorContext actor, Vec3 entry, Vec3 incoming,
                                                 Vec3 exit, Vec3 outgoing, Consumer<Projectile> onSuccess) {
        return VectorSpaceRuntime.relay(actor, entry, unit(incoming), exit, unit(outgoing), onSuccess);
    }

    public record Path(Vec3 position, Vec3 velocity) {}

    /** Pure rigid transform shared by trajectory previews and server-authoritative crossings. */
    public static Path transformPath(Vec3 entry, Vec3 incoming, Vec3 exit, Vec3 outgoing,
                                     Vec3 point, Vec3 velocity) {
        requireFinite(entry);
        requireFinite(exit);
        requireFinite(point);
        requireFinite(velocity);
        var from = unit(incoming);
        var to = unit(outgoing);
        var axis = from.cross(to);
        double sine = axis.length();
        double cosine = Math.clamp(from.dot(to), -1, 1);
        if (sine < 1.0e-12) {
            if (cosine > 0) return new Path(exit.add(point.subtract(entry)), velocity);
            // A half-turn is ambiguous. Keep world up for horizontal shots, east for vertical ones.
            var up = Math.abs(from.y) > .999 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
            axis = unit(up.subtract(from.scale(up.dot(from))));
            sine = 0;
            cosine = -1;
        } else {
            axis = axis.scale(1 / sine);
        }
        return new Path(exit.add(rotate(point.subtract(entry), axis, sine, cosine)),
                rotate(velocity, axis, sine, cosine));
    }

    private static Vec3 rotate(Vec3 v, Vec3 axis, double sine, double cosine) {
        return v.scale(cosine).add(axis.cross(v).scale(sine)).add(axis.scale(axis.dot(v) * (1 - cosine)));
    }

    private static Vec3 unit(Vec3 vector) {
        requireFinite(vector);
        if (vector.lengthSqr() < 1.0e-12) throw new IllegalArgumentException("Missing flight direction");
        return vector.scale(1 / vector.length());
    }

    private static void requireFinite(Vec3 vector) {
        if (vector == null || !Double.isFinite(vector.lengthSqr())) {
            throw new IllegalArgumentException("Non-finite spatial vector");
        }
    }
}
