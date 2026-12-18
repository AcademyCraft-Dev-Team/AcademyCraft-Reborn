package org.academy.api.server.time;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public sealed interface TemporalScope permits TemporalScope.Save,
        TemporalScope.Dimension, TemporalScope.Sphere, TemporalScope.Entities {
    static Save save() {
        return Save.INSTANCE;
    }

    static Dimension dimension(ResourceKey<Level> dimension) {
        return new Dimension(dimension);
    }

    static Sphere sphere(
            ResourceKey<Level> dimension,
            Vec3 center,
            double radius
    ) {
        return new Sphere(dimension, center, radius);
    }

    static Entities entities(Collection<UUID> entityIds) {
        return new Entities(Set.copyOf(entityIds));
    }

    boolean contains(ResourceKey<Level> dimension, @Nullable Vec3 position);

    default boolean contains(
            ResourceKey<Level> dimension,
            @Nullable Vec3 position,
            @Nullable UUID entityId
    ) {
        return contains(dimension, position);
    }

    boolean isSpatial();

    record Save() implements TemporalScope {
        private static final Save INSTANCE = new Save();

        @Override
        public boolean contains(ResourceKey<Level> dimension, @Nullable Vec3 position) {
            return true;
        }

        @Override
        public boolean isSpatial() {
            return false;
        }
    }

    record Dimension(ResourceKey<Level> dimension) implements TemporalScope {
        public Dimension {
            Objects.requireNonNull(dimension, "dimension");
        }

        @Override
        public boolean contains(
                ResourceKey<Level> candidateDimension,
                @Nullable Vec3 position
        ) {
            return dimension.equals(candidateDimension);
        }

        @Override
        public boolean isSpatial() {
            return false;
        }
    }

    record Sphere(
            ResourceKey<Level> dimension,
            Vec3 center,
            double radius
    ) implements TemporalScope {
        public Sphere {
            Objects.requireNonNull(dimension, "dimension");
            Objects.requireNonNull(center, "center");
            if (!Double.isFinite(center.x)
                    || !Double.isFinite(center.y)
                    || !Double.isFinite(center.z)) {
                throw new IllegalArgumentException("Sphere center must be finite.");
            }
            if (!Double.isFinite(radius) || radius <= 0.0D) {
                throw new IllegalArgumentException("Sphere radius must be finite and positive.");
            }
        }

        @Override
        public boolean contains(
                ResourceKey<Level> candidateDimension,
                @Nullable Vec3 position
        ) {
            return position != null
                    && dimension.equals(candidateDimension)
                    && center.distanceToSqr(position) <= radius * radius;
        }

        @Override
        public boolean isSpatial() {
            return true;
        }
    }

    record Entities(Set<UUID> entityIds) implements TemporalScope {
        public Entities {
            Objects.requireNonNull(entityIds, "entityIds");
            if (entityIds.isEmpty()) {
                throw new IllegalArgumentException(
                        "Entity temporal scope requires at least one UUID."
                );
            }
            entityIds = Set.copyOf(entityIds);
        }

        @Override
        public boolean contains(ResourceKey<Level> dimension, @Nullable Vec3 position) {
            return false;
        }

        @Override
        public boolean contains(
                ResourceKey<Level> dimension,
                @Nullable Vec3 position,
                @Nullable UUID entityId
        ) {
            return entityId != null && entityIds.contains(entityId);
        }

        @Override
        public boolean isSpatial() {
            return false;
        }
    }
}
