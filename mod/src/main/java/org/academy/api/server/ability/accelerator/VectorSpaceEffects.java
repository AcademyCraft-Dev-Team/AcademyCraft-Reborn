package org.academy.api.server.ability.accelerator;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.ability.AbilityActorContext;
import org.academy.api.server.ability.AbilityExecutionHandle;
import org.academy.api.server.ability.program.PrecisionOperationAreas;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramNodeCatalog;
import org.academy.internal.common.ability.accelerator.space.VectorSpaceRuntime;
import org.academy.internal.common.ability.program.OwnedProjectileLaunches;
import org.jspecify.annotations.Nullable;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

public final class VectorSpaceEffects {
    private VectorSpaceEffects() {}

    public enum TranslationReason { OK, INVALID_TARGET, INVALID_OFFSET, OUT_OF_RANGE, BLOCKED, PROTECTED, UNLOADED, IMMUNE }

    public record PrecisionTranslation(ServerPlayer caster, boolean preview, Predicate<Vec3> additional)
            implements Predicate<Vec3> {
        @Override public boolean test(Vec3 point) {
            var binding = org.academy.api.server.ability.program.PrecisionTarget.current(caster);
            if (binding != null) return binding.permits(point) && additional.test(point);
            var category = AcceleratorProgramNodeCatalog.ACCELERATOR;
            return PrecisionOperationAreas.permits(caster, category, PrecisionOperationAreas.Use.ACTION, point)
                    && (!preview || PrecisionOperationAreas.permits(caster, category, PrecisionOperationAreas.Use.QUERY, point))
                    && additional.test(point);
        }
    }

    public record Translation(TranslationReason reason, Vec3 destination) {
        public boolean success() { return reason == TranslationReason.OK; }
    }

    public static Translation previewTranslation(AbilityActorContext actor, LivingEntity target, Vec3 offset,
                                                 Predicate<Vec3> allowed) {
        return VectorSpaceRuntime.translation(actor, target, offset, allowed, false);
    }

    public static Translation translate(AbilityActorContext actor, LivingEntity target, Vec3 offset,
                                        Predicate<Vec3> allowed) {
        return VectorSpaceRuntime.translation(actor, target, offset, allowed, true);
    }

    public static Translation previewTranslation(AbilityActorContext actor, BlockPos source, Vec3 offset,
                                                 Predicate<Vec3> allowed) {
        return VectorSpaceRuntime.translation(actor, source, offset, allowed, false);
    }

    public static Translation translate(AbilityActorContext actor, BlockPos source, Vec3 offset,
                                        Predicate<Vec3> allowed) {
        return VectorSpaceRuntime.translation(actor, source, offset, allowed, true);
    }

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

        public BlockPos blockOffset() {
            var v = offset();
            var best = BlockPos.ZERO;
            double error = Double.POSITIVE_INFINITY;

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

    public static AutoCloseable watch(LivingEntity subject, Consumer<Displacement> listener) {
        return watch(subject, subject, listener);
    }

    public static AutoCloseable watch(LivingEntity observer, LivingEntity subject, Consumer<Displacement> listener) {
        return VectorSpaceRuntime.watch(observer, subject, listener);
    }

    public static AutoCloseable watchBlock(LivingEntity observer, BlockPos source, Consumer<Displacement> listener) {
        return VectorSpaceRuntime.watchBlock(observer, source, listener);
    }

    public static boolean copy(AbilityActorContext actor, Displacement sample) {
        return VectorSpaceRuntime.copy(actor, sample);
    }

    public static boolean copyBlock(AbilityActorContext actor, Displacement sample, BlockPos source,
                                    Predicate<BlockPos> allowed) {
        return VectorSpaceRuntime.copyBlock(actor, sample, source, allowed);
    }

    public record ProjectileMove(boolean success, String reason, Vec3 position, Vec3 velocity) {}

    public static boolean ownedProjectile(LivingEntity owner, Projectile shot) {
        return VectorSpaceRuntime.ownedProjectile(owner, shot);
    }

    public static Optional<Projectile> latestOwnedProjectile(LivingEntity owner) {
        return OwnedProjectileLaunches.latest(owner);
    }

    public static ProjectileMove previewProjectile(AbilityActorContext actor, Projectile shot,
                                                  @Nullable Vec3 exit, @Nullable Vec3 direction) {
        return VectorSpaceRuntime.projectile(actor, shot, exit, direction, false);
    }

    public static ProjectileMove moveProjectile(AbilityActorContext actor, Projectile shot,
                                               @Nullable Vec3 exit, @Nullable Vec3 direction) {
        return VectorSpaceRuntime.projectile(actor, shot, exit, direction, true);
    }

    public static AbilityExecutionHandle bend(AbilityActorContext actor, Vec3 point, Vec3 direction,
                                                Consumer<Projectile> onSuccess) {
        return VectorSpaceRuntime.bend(actor, point, unit(direction), onSuccess);
    }

    public static AbilityExecutionHandle relay(AbilityActorContext actor, Vec3 entry, Vec3 incoming,
                                                 Vec3 exit, Vec3 outgoing, Consumer<Projectile> onSuccess) {
        return VectorSpaceRuntime.relay(actor, entry, unit(incoming), exit, unit(outgoing), onSuccess);
    }

    public record Path(Vec3 position, Vec3 velocity) {}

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
