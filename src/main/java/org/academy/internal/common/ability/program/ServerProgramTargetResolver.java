package org.academy.internal.common.ability.program;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.ClipContext.Block;
import net.minecraft.world.level.ClipContext.Fluid;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.ability.WorldBlockTargets;
import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.api.common.ability.program.ProgramTargetResolver;
import org.academy.api.common.ability.program.ProgramVector;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.api.common.ability.program.ProgramStructureReference;
import org.academy.api.common.structure.StructureDynamics;
import org.academy.api.common.structure.StructureLifecycle;
import org.academy.api.common.structure.StructureQueries;
import org.academy.api.common.structure.StructureSpaces;
import org.academy.internal.common.world.damagesource.PvpSetting;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

import static org.academy.internal.common.ability.program.ProgramQueryProfiling.Counter.*;
import static org.academy.internal.common.ability.program.ProgramQueryProfiling.Zone.*;

/**
 * Shared bounded world-query implementation for server-owned ability program runtimes.
 */
public final class ServerProgramTargetResolver implements ProgramTargetResolver {
    private final ServerPlayer player;
    private final double maximumRange;
    private final int maximumResults;

    public ServerProgramTargetResolver(
            ServerPlayer player,
            double maximumRange,
            int maximumResults
    ) {
        this.player = Objects.requireNonNull(player, "player");
        if (!Double.isFinite(maximumRange) || maximumRange <= 0.0 || maximumResults <= 0) {
            throw new IllegalArgumentException("Program target limits must be positive");
        }
        this.maximumRange = maximumRange;
        this.maximumResults = maximumResults;
    }

    @Override
    public Object caster() {
        return player;
    }

    @Override
    public Optional<Object> lookTarget() {
        var look = player.getViewVector(1.0f);
        if (!finiteNonZero(look)) return Optional.empty();
        return raycastEntity(
                worldPosition(player.getEyePosition()),
                new ProgramDirection(look.x, look.y, look.z),
                maximumRange
        );
    }

    @Override
    public Optional<ProgramBlockPosition> lookBlockTarget() {
        var look = player.getViewVector(1.0f);
        if (!finiteNonZero(look)) return Optional.empty();
        return raycastBlock(
                worldPosition(player.getEyePosition()),
                new ProgramDirection(look.x, look.y, look.z),
                maximumRange
        );
    }

    @Override
    public Optional<ProgramWorldPosition> positionOf(Object entityReference) {
        if (!(entityReference instanceof Entity entity) || !sameQueryableEntity(entity)) {
            return Optional.empty();
        }
        return Optional.of(worldPosition(entity.position()));
    }

    @Override
    public Optional<ProgramDirection> lookDirectionOf(Object entityReference) {
        if (!(entityReference instanceof Entity entity) || !sameQueryableEntity(entity)) {
            return Optional.empty();
        }
        var look = entity.getLookAngle();
        if (!finiteNonZero(look)) return Optional.empty();
        return Optional.of(new ProgramDirection(look.x, look.y, look.z));
    }

    @Override
    public Optional<ProgramStructureReference> lookStructureTarget() {
        if (!player.isAlive() || player.isRemoved()) return Optional.empty();
        var eye = player.getEyePosition();
        var look = player.getLookAngle();
        if (!finite(eye) || !finiteNonZero(look)) return Optional.empty();
        return StructureQueries.raycast(level(), eye, eye.add(look.normalize().scale(maximumRange)))
                .map(hit -> new ProgramStructureReference(hit.block().structure(), hit.runtimeId()));
    }

    @Override
    public Optional<StructureDynamics.State> structureMotion(ProgramStructureReference reference) {
        Objects.requireNonNull(reference, "reference");
        if (!player.isAlive() || player.isRemoved()
                || !reference.reference().dimension().equals(level().dimension().identifier())) return Optional.empty();
        var handle = StructureSpaces.resolve(level().getServer(), reference.reference()).orElse(null);
        if (!reference.matches(handle) || handle.lifecycle() != StructureLifecycle.ACTIVE) return Optional.empty();
        // A saved program reference is not an unlimited remote telemetry capability.
        return StructureDynamics.motion(level(), reference.reference())
                .filter(motion -> isWithinRadius(player.getEyePosition(),
                        motion.pose().localToWorldPoint(motion.localCenterOfMass()), maximumRange));
    }

    @Override
    public List<ProgramStructureReference> structuresAround(ProgramWorldPosition center, double radius) {
        try (var profile = ProgramQueryProfiling.begin(STRUCTURES_AROUND)) {
            var point = requireLocalPosition(center);
            var boundedRadius = requireRange(radius);
            if (!player.isAlive() || player.isRemoved()) {
                profile.count(UNAVAILABLE, 1);
                return List.of();
            }
            var candidates = StructureQueries.nearby(level(), point, boundedRadius);
            profile.count(CANDIDATES, candidates.size());
            var result = candidates.stream()
                    .filter(hit -> StructureQueries.proximity(level(), hit.reference(), player.position())
                            .filter(actorDistance -> actorDistance.runtimeId().equals(hit.runtimeId())
                                    && actorDistance.distance() <= maximumRange).isPresent())
                    .limit(maximumResults)
                    .map(hit -> new ProgramStructureReference(hit.reference(), hit.runtimeId())).toList();
            profile.count(RESULTS, result.size());
            return result;
        }
    }

    @Override
    public OptionalDouble structureDistanceTo(ProgramStructureReference reference, ProgramWorldPosition point) {
        try (var profile = ProgramQueryProfiling.begin(STRUCTURE_DISTANCE)) {
            var origin = requireLocalPosition(point);
            if (!player.isAlive() || player.isRemoved()
                    || !reference.reference().dimension().equals(point.dimension())) {
                profile.count(UNAVAILABLE, 1);
                return OptionalDouble.empty();
            }
            var proximity = StructureQueries.proximity(level(), reference.reference(), origin)
                    .filter(hit -> hit.runtimeId().equals(reference.runtimeId()));
            if (proximity.isEmpty() || StructureQueries.proximity(level(), reference.reference(), player.position())
                    .filter(hit -> hit.runtimeId().equals(reference.runtimeId()) && hit.distance() <= maximumRange).isEmpty()) {
                profile.count(UNAVAILABLE, 1);
                return OptionalDouble.empty();
            }
            profile.count(RESULTS, 1);
            return OptionalDouble.of(proximity.get().distance());
        }
    }

    @Override public boolean isStructureValid(ProgramStructureReference reference) {
        return structureDistanceTo(reference, worldPosition(player.position())).isPresent();
    }

    @Override public Optional<org.academy.api.common.structure.StructureBlockSummary> structureContents(ProgramStructureReference reference) {
        try (var profile = ProgramQueryProfiling.begin(STRUCTURE_CONTENTS)) {
            if (!isStructureValid(reference)) { profile.count(UNAVAILABLE, 1); return Optional.empty(); }
            var result = StructureSpaces.resolve(level().getServer(), reference.reference()).filter(reference::matches)
                    .flatMap(handle -> handle.world().summarize(4_096));
            profile.count(result.isPresent() ? COMPLETE : UNAVAILABLE, 1);
            return result;
        }
    }

    @Override public Optional<org.academy.api.common.ability.program.ProgramStructureSource> structureSource(ProgramStructureReference reference) {
        if (!isStructureValid(reference)
                || !org.academy.internal.common.structure.upgrade.lifecycle.LiveStructureProvenance.healthy(level().getServer())) return Optional.empty();
        var metadata = org.academy.internal.common.structure.upgrade.lifecycle.LiveStructureProvenance.metadata(level().getServer(), reference.reference());
        return Optional.of(new org.academy.api.common.ability.program.ProgramStructureSource(metadata,
                metadata.flatMap(org.academy.api.common.structure.upgrade.StructureProvenance.Metadata::ownerId)
                        .filter(player.getUUID()::equals).isPresent()));
    }

    @Override
    public Optional<ProgramVector> motionOf(Object entityReference) {
        if (!(entityReference instanceof Entity entity) || !sameQueryableEntity(entity)) {
            return Optional.empty();
        }
        return ProgramTargetResolver.super.motionOf(entity);
    }

    @Override
    public OptionalDouble heightOf(Object entityReference) {
        if (!(entityReference instanceof Entity entity) || !sameQueryableEntity(entity)) {
            return OptionalDouble.empty();
        }
        return ProgramTargetResolver.super.heightOf(entity);
    }

    @Override
    public List<?> entitiesAround(ProgramWorldPosition center, double radius) {
        try (var profile = ProgramQueryProfiling.begin(ENTITIES_AROUND)) {
            var origin = requireLocalPosition(center);
            var boundedRadius = requireRange(radius);
            int[] counts = profile.enabled() ? new int[2] : null;
            var candidates = level().getEntities(
                            player,
                            new AABB(origin, origin).inflate(boundedRadius),
                            entity -> {
                                if (counts != null) counts[0]++;
                                var accepted = entity.isAlive()
                                    && !entity.isRemoved()
                                    && !entity.isSpectator()
                                    && !PvpSetting.shouldPrevent(player, entity)
                                    && isWithinRadius(origin, entity.position(), boundedRadius);
                                if (counts != null && accepted) counts[1]++;
                                return accepted;
                            }
                    );
            var result = ProgramEntityTargetOrder.sortedLimit(candidates, maximumResults, Entity::getUUID);
            if (counts != null) {
                profile.count(CANDIDATES, counts[0]);
                profile.count(ACCEPTED, counts[1]);
                profile.count(TRUNCATED, Math.max(0, counts[1] - result.size()));
            }
            profile.count(RESULTS, result.size());
            return result;
        }
    }

    @Override
    public Optional<ProgramBlockPosition> raycastBlock(
            ProgramWorldPosition origin,
            ProgramDirection direction,
            double maximumDistance
    ) {
        var start = requireLocalPosition(origin);
        var distance = requireRange(maximumDistance);
        var end = start.add(normalized(direction).scale(distance));
        var hit = level().clip(new ClipContext(
                start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (hit.getType() != HitResult.Type.BLOCK) return Optional.empty();
        var block = hit.getBlockPos();
        return Optional.of(new ProgramBlockPosition(
                level().dimension().identifier(), block.getX(), block.getY(), block.getZ()));
    }

    @Override
    public Optional<ProgramDirection> blockNormalFromView(
            Object entityReference,
            double maximumDistance
    ) {
        if (!(entityReference instanceof Entity entity) || !sameQueryableEntity(entity)) {
            return Optional.empty();
        }
        var look = entity.getViewVector(1.0f);
        if (!finiteNonZero(look)) return Optional.empty();
        var distance = requireRange(maximumDistance);
        return clipNormal(entity, entity.getEyePosition(), look, distance);
    }

    @Override
    public Optional<ProgramDirection> raycastBlockNormal(
            ProgramWorldPosition origin,
            ProgramDirection direction,
            double maximumDistance
    ) {
        return clipNormal(
                player,
                requireLocalPosition(origin),
                normalized(direction),
                requireRange(maximumDistance)
        );
    }

    @Override
    public Optional<Object> raycastEntity(
            ProgramWorldPosition origin,
            ProgramDirection direction,
            double maximumDistance
    ) {
        var start = requireLocalPosition(origin);
        var distance = requireRange(maximumDistance);
        var fullEnd = start.add(normalized(direction).scale(distance));
        var end = WorldBlockTargets.clip(player, start, fullEnd, ClipContext.Block.COLLIDER).position();
        var hit = ProjectileUtil.getEntityHitResult(
                level(),
                player,
                start,
                end,
                new AABB(start, end).inflate(1.0),
                entity -> entity != player
                        && entity.isAlive()
                        && !entity.isRemoved()
                        && !entity.isSpectator()
                        && !PvpSetting.shouldPrevent(player, entity)
                        && entity.isPickable(),
                0.3f
        );
        return hit == null ? Optional.empty() : Optional.of(hit.getEntity());
    }

    public Vec3 requireLocalPosition(ProgramWorldPosition position) {
        Objects.requireNonNull(position, "position");
        if (!position.dimension().equals(level().dimension().identifier())) {
            throw new IllegalArgumentException("Position is in another dimension");
        }
        var value = new Vec3(position.x(), position.y(), position.z());
        if (!finite(value)) throw new IllegalArgumentException("Position is not finite");
        if (!isWithinRadius(player.position(), value, maximumRange)) {
            throw new IllegalArgumentException("Query origin is outside the allowed area");
        }
        return value;
    }

    public boolean sameUsableLevel(Entity entity) {
        return entity.level() == level() && entity.isAlive() && !entity.isRemoved();
    }

    private boolean sameQueryableEntity(Entity entity) {
        return sameUsableLevel(entity)
                && isWithinRadius(player.position(), entity.position(), maximumRange);
    }

    public ServerLevel level() {
        return player.level();
    }

    /**
     * Uses the same spherical distance rule as range-limited program actions.
     */
    public static boolean isWithinRadius(Vec3 center, Vec3 position, double radius) {
        return center != null
                && position != null
                && Double.isFinite(radius)
                && radius >= 0.0
                && finite(center)
                && finite(position)
                && position.distanceToSqr(center) <= radius * radius;
    }

    private ProgramWorldPosition worldPosition(Vec3 position) {
        return new ProgramWorldPosition(
                level().dimension().identifier(), position.x, position.y, position.z);
    }

    private double requireRange(double range) {
        if (!Double.isFinite(range) || range < 0.0 || range > maximumRange) {
            throw new IllegalArgumentException("Query range is outside the allowed limit");
        }
        return range;
    }

    private static Vec3 normalized(ProgramDirection direction) {
        Objects.requireNonNull(direction, "direction");
        var value = new Vec3(direction.x(), direction.y(), direction.z());
        if (!finiteNonZero(value)) throw new IllegalArgumentException("Direction is invalid");
        return value.normalize();
    }

    /** End of a normalized ray limited by both its explicit length and the caster's range sphere. */
    static Vec3 rayEnd(Vec3 caster, Vec3 start, Vec3 unitDirection, double length, double range) {
        var offset = start.subtract(caster);
        var projection = offset.dot(unitDirection);
        var discriminant = projection * projection + range * range - offset.lengthSqr();
        var exit = discriminant < 0 ? 0 : Math.max(0, -projection + Math.sqrt(discriminant));
        return start.add(unitDirection.scale(Math.min(length, exit)));
    }

    private Optional<ProgramDirection> clipNormal(
            Entity source,
            Vec3 start,
            Vec3 direction,
            double distance
    ) {
        var end = rayEnd(player.position(), start, direction.normalize(), distance, maximumRange);
        return Optional.ofNullable(WorldBlockTargets.clip(source, start, end, ClipContext.Block.COLLIDER).normal())
                .map(normal -> new ProgramDirection(normal.x, normal.y, normal.z));
    }

    private static boolean finite(Vec3 value) {
        return value != null
                && Double.isFinite(value.x)
                && Double.isFinite(value.y)
                && Double.isFinite(value.z);
    }

    private static boolean finiteNonZero(Vec3 value) {
        return finite(value) && value.lengthSqr() > 1.0E-12;
    }
}
