package org.academy.api.server.ability.spatial;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.common.ability.spatial.SingleEntityTransfer;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Server-authoritative, single-entity coordinate transfer. SEND and FETCH differ only in their
 * addresses. Callers own skill admission and resource charging; a request grants neither.
 * The predicate overload preserves the original ordinary-vanilla-mob policy. Explicit Admission
 * enables mod mobs, players, cooperation and self-targeting. Riders, leashed mobs, the vanilla
 * dragon and wither remain unsupported. Physical structures use their dedicated transfer API.
 */
public final class EntitySpatialTransfers {
    private EntitySpatialTransfers() {}

    /** Absolute feet position; dimension coordinates are never scaled implicitly. */
    public record Address(ResourceKey<Level> dimension, Vec3 position) {
        public Address {
            Objects.requireNonNull(dimension, "dimension");
            Objects.requireNonNull(position, "position");
            if (!Double.isFinite(position.x) || !Double.isFinite(position.y)
                    || !Double.isFinite(position.z)) throw new IllegalArgumentException("Non-finite transfer address");
        }
    }

    /** A UUID is only accepted within one block of the expected source address. */
    public record Target(UUID uuid, Address expectedSource) {
        public Target {
            Objects.requireNonNull(uuid, "uuid");
            Objects.requireNonNull(expectedSource, "expectedSource");
        }
    }

    public enum Status {
        TRANSFERRED, INVALID_CASTER, UNKNOWN_DIMENSION, TARGET_STALE, UNSUPPORTED,
        DENIED, BLOCKED, BUDGET_EXCEEDED, REJECTED, RECOVERY_REQUIRED
    }

    /** Trusted server policy. Cooperation exempts bilateral PVP admission while retaining movement defenses. */
    public record Admission(Predicate<Entity> targets, boolean players, boolean modEntities,
                            boolean self, boolean allies, boolean cooperative) {
        public Admission { Objects.requireNonNull(targets); }
        public Admission(Predicate<Entity> targets, boolean players, boolean modEntities, boolean self, boolean allies) {
            this(targets, players, modEntities, self, allies, false);
        }
    }

    /**
     * entity is the current authoritative instance on success or a verified restored source on
     * rejection. RECOVERY_REQUIRED retains the original reference for diagnostics; callers must
     * not create another copy. Recovery after arbitrary third-party callbacks is not guaranteed.
     */
    public record Result(Status status, @Nullable Entity entity) {
        public boolean transferred() { return status == Status.TRANSFERRED; }
    }

    /**
     * Runs on the server thread. The additional permission is a trusted server-side admission
     * supplied by the skill/program, never a client-provided flag. Built-in movement, alliance and
     * world-interaction gates still apply. At most four destination chunks are loaded temporarily;
     * remote sources must already be loaded. Rejected admission never removes the source.
     */
    public static Result transfer(LivingEntity caster, Target target, Address destination,
                                  Predicate<Entity> admittedTarget) {
        return transfer(caster, target, destination, new Admission(admittedTarget, false, false, false, false));
    }

    public static Result transfer(LivingEntity caster, Target target, Address destination, Admission admission) {
        return SingleEntityTransfer.transfer(caster, target, destination, admission);
    }
}
