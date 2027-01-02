package org.academy.api.server.ability.spatial;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademySpatialServices;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;

public final class EntitySpatialTransfers {
    private EntitySpatialTransfers() {
    }

    public static Result transfer(LivingEntity caster, Target target, Address destination,
                                  Predicate<Entity> admittedTarget) {
        return transfer(caster, target, destination, new Admission(admittedTarget, false, false, false, false));
    }

    public static Result transfer(LivingEntity caster, Target target, Address destination, Admission admission) {
        return AcademySpatialServices.transfer(caster, target, destination, admission);
    }

    public enum Status {
        TRANSFERRED, INVALID_CASTER, UNKNOWN_DIMENSION, TARGET_STALE, UNSUPPORTED,
        DENIED, BLOCKED, BUDGET_EXCEEDED, REJECTED, RECOVERY_REQUIRED
    }

    public record Address(ResourceKey<Level> dimension, Vec3 position) {
        public Address {
            Objects.requireNonNull(dimension, "dimension");
            Objects.requireNonNull(position, "position");
            if (!Double.isFinite(position.x) || !Double.isFinite(position.y)
                    || !Double.isFinite(position.z)) throw new IllegalArgumentException("Non-finite transfer address");
        }
    }

    public record Target(UUID uuid, Address expectedSource) {
        public Target {
            Objects.requireNonNull(uuid, "uuid");
            Objects.requireNonNull(expectedSource, "expectedSource");
        }
    }

    public record Admission(Predicate<Entity> targets, boolean players, boolean modEntities,
                            boolean self, boolean allies, boolean cooperative) {
        public Admission {
            Objects.requireNonNull(targets);
        }

        public Admission(Predicate<Entity> targets, boolean players, boolean modEntities, boolean self, boolean allies) {
            this(targets, players, modEntities, self, allies, false);
        }
    }

    public record Result(Status status, @Nullable Entity entity) {
        public boolean transferred() {
            return status == Status.TRANSFERRED;
        }
    }
}
