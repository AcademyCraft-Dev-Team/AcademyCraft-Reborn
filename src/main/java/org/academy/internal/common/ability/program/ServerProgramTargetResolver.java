package org.academy.internal.common.ability.program;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.structure.upgrade.StructureProvenance;
import org.academy.api.server.ability.WorldBlockTargets;
import org.academy.api.server.ability.program.PrecisionOperationAreas.Sphere;
import org.academy.api.server.ability.program.ProgramSpacePolicy;
import org.academy.api.common.entitycontrol.PerceptionDecision;
import org.academy.internal.common.ability.mentalout.control.MentalPerceptionRuntime;
import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.api.common.ability.program.ProgramStructureSource;
import org.academy.api.common.ability.program.ProgramTargetResolver;
import org.academy.api.common.ability.program.ProgramVector;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.api.common.ability.program.ProgramStructureReference;
import org.academy.api.common.structure.StructureBlockSummary;
import org.academy.api.common.structure.StructureDynamics;
import org.academy.api.common.structure.StructureLifecycle;
import org.academy.api.common.structure.StructureQueries;
import org.academy.api.common.structure.StructureSpaces;
import org.academy.internal.common.erosion.ErosionFragment;
import org.academy.internal.common.structure.upgrade.lifecycle.LiveStructureProvenance;
import org.academy.internal.common.world.damagesource.PvpSetting;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Predicate;
import java.util.function.Supplier;

import static org.academy.internal.common.ability.program.ProgramQueryProfiling.Counter.*;
import static org.academy.internal.common.ability.program.ProgramQueryProfiling.Zone.*;

/**
 * Shared bounded world-query implementation for server-owned ability program runtimes.
 */
public final class ServerProgramTargetResolver implements ProgramTargetResolver {
    private final ServerPlayer player;
    private final Supplier<ProgramReach.Area> queryArea;
    private final int maximumResults;

    public ServerProgramTargetResolver(
            ServerPlayer player,
            Identifier category,
            int maximumResults
    ) {
        this(player, ProgramReach.query(player, category)::resolve, maximumResults);
    }

    public ServerProgramTargetResolver(ServerPlayer player, double radius, int maximumResults) {
        this(player, () -> new ProgramReach.Area(List.of(new Sphere(player.position(), radius))), maximumResults);
    }

    private ServerProgramTargetResolver(ServerPlayer player, Supplier<ProgramReach.Area> queryArea, int maximumResults) {
        this.player = Objects.requireNonNull(player, "player");
        if (maximumResults <= 0) {
            throw new IllegalArgumentException("Program target limits must be positive");
        }
        this.queryArea = queryArea;
        this.maximumResults = maximumResults;
    }

    @Override
    public Object caster() {
        return player;
    }

    @Override
    public Optional<Object> lookTarget() {
        var look = ProgramSight.direction(player);
        if (!finiteNonZero(look)) return Optional.empty();
        var range = canProject() ? ProjectedQuery.RAY_LIMIT : queryArea.get().spheres().getFirst().radius();
        return raycastEntity(
                worldPosition(ProgramSight.eye(player)),
                new ProgramDirection(look.x, look.y, look.z),
                range
        );
    }

    @Override
    public Optional<ProgramBlockPosition> lookBlockTarget() {
        var look = ProgramSight.direction(player);
        if (!finiteNonZero(look)) return Optional.empty();
        var range = canProject() ? ProjectedQuery.RAY_LIMIT : queryArea.get().spheres().getFirst().radius();
        return raycastBlock(
                worldPosition(ProgramSight.eye(player)),
                new ProgramDirection(look.x, look.y, look.z),
                range
        );
    }

    @Override
    public Optional<ProgramWorldPosition> positionOf(Object entityReference) {
        if (!(entityReference instanceof Entity entity) || !sameQueryableEntity(entity)) {
            return Optional.empty();
        }
        return Optional.of(new ProgramWorldPosition(entity.level().dimension().identifier(), entity.getX(), entity.getY(), entity.getZ()));
    }

    @Override
    public Optional<ProgramDirection> lookDirectionOf(Object entityReference) {
        if (!(entityReference instanceof Entity entity) || !sameQueryableEntity(entity)) {
            return Optional.empty();
        }
        var look = entity == player ? ProgramSight.direction(player) : entity.getLookAngle();
        if (!finiteNonZero(look)) return Optional.empty();
        return Optional.of(new ProgramDirection(look.x, look.y, look.z));
    }

    @Override
    public Optional<ProgramStructureReference> lookStructureTarget() {
        if (!player.isAlive() || player.isRemoved()) return Optional.empty();
        var eye = ProgramSight.eye(player);
        var look = ProgramSight.direction(player);
        if (!finite(eye) || !finiteNonZero(look)) return Optional.empty();
        if (canProject()) {
            return raycastStructureProjected(level(), player, eye, look.normalize(), ProjectedQuery.RAY_LIMIT);
        }
        var area = queryArea.get();
        return StructureQueries.raycast(level(), eye, area.rayEnd(eye, look.normalize(), area.spheres().getFirst().radius()))
                .map(hit -> new ProgramStructureReference(hit.block().structure(), hit.runtimeId()));
    }

    static Optional<ProgramStructureReference> raycastStructureProjected(
            ServerLevel level, ServerPlayer player, Vec3 start, Vec3 unitDirection, double distance
    ) {
        var clamped = Math.min(distance, ProjectedQuery.RAY_LIMIT);
        if (clamped < 1.0E-6) return Optional.empty();
        var startPos = BlockPos.containing(start);
        if (ProgramProjection.loaded(level, startPos) == null || !level.mayInteract(player, startPos)) {
            return Optional.empty();
        }
        var end = start.add(unitDirection.scale(clamped));
        var clip = WorldBlockTargets.clip(level, player.level() == level ? player : null, start, end, ClipContext.Block.OUTLINE);
        if (clip.source() != WorldBlockTargets.Source.STRUCTURE) return Optional.empty();
        var hitPoint = clip.position();
        var hitDistance = start.distanceTo(hitPoint);
        var segmentStart = hitDistance <= 250.0 ? start : hitPoint.subtract(unitDirection.scale(250.0));
        var segmentEnd = hitPoint.add(unitDirection.scale(1.0));
        return StructureQueries.raycast(level, segmentStart, segmentEnd)
                .filter(hit -> {
                    var pos = BlockPos.containing(hit.worldPoint());
                    return ProgramProjection.loaded(level, pos) != null && level.mayInteract(player, pos);
                })
                .map(hit -> new ProgramStructureReference(hit.block().structure(), hit.runtimeId()));
    }

    @Override
    public Optional<StructureDynamics.State> structureMotion(ProgramStructureReference reference) {
        Objects.requireNonNull(reference, "reference");
        if (!player.isAlive() || player.isRemoved()
                || !reference.reference().dimension().equals(level().dimension().identifier())) return Optional.empty();
        var handle = StructureSpaces.resolve(level().getServer(), reference.reference()).orElse(null);
        if (!reference.matches(handle) || handle.lifecycle() != StructureLifecycle.ACTIVE) return Optional.empty();
        // A saved program reference is not an unlimited remote telemetry capability unless crossing the abyss.
        var area = queryArea.get();
        return StructureDynamics.motion(level(), reference.reference())
                .filter(motion -> permitsPoint(level(), area, motion.pose().localToWorldPoint(motion.localCenterOfMass())));
    }

    @Override
    public List<ProgramStructureReference> structuresAround(ProgramWorldPosition center, double radius) {
        return structuresAround(center, radius, _ -> true);
    }

    @Override
    public List<ProgramStructureReference> structuresAround(ProgramWorldPosition center, double radius,
                                                           Predicate<ProgramStructureReference> accepts) {
        try (var profile = ProgramQueryProfiling.begin(STRUCTURES_AROUND)) {
            var area = queryArea.get();
            var projected = canProject();
            var point = projected ? requireLoadedSameDimensionPosition(center) : requireLocalPosition(center, area);
            var boundedRadius = projected
                    ? Math.min(requireNonNegativeFinite(radius), StructureQueries.MAX_RAY_LENGTH)
                    : requireRange(radius, area);
            if (!player.isAlive() || player.isRemoved()) {
                profile.count(UNAVAILABLE, 1);
                return List.of();
            }
            var candidates = StructureQueries.nearby(level(), point, boundedRadius);
            profile.count(CANDIDATES, candidates.size());
            var result = candidates.stream()
                    .filter(hit -> projected
                            ? structurePermittedProjected(hit.closestPoint())
                            : structureInArea(new ProgramStructureReference(hit.reference(), hit.runtimeId()), area))
                    .map(hit -> new ProgramStructureReference(hit.reference(), hit.runtimeId()))
                    .filter(accepts).limit(maximumResults).toList();
            profile.count(RESULTS, result.size());
            return result;
        }
    }

    @Override
    public OptionalDouble structureDistanceTo(ProgramStructureReference reference, ProgramWorldPosition point) {
        try (var profile = ProgramQueryProfiling.begin(STRUCTURE_DISTANCE)) {
            var projected = canProject();
            var origin = projected ? requireLoadedSameDimensionPosition(point) : requireLocalPosition(point);
            if (!player.isAlive() || player.isRemoved()
                    || !reference.reference().dimension().equals(point.dimension())) {
                profile.count(UNAVAILABLE, 1);
                return OptionalDouble.empty();
            }
            var proximity = StructureQueries.proximity(level(), reference.reference(), origin)
                    .filter(hit -> hit.runtimeId().equals(reference.runtimeId()));
            if (proximity.isEmpty() || !(projected
                    ? structurePermittedProjected(proximity.get().closestPoint())
                    : structureInArea(reference, queryArea.get()))) {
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

    private boolean structureInArea(ProgramStructureReference reference, ProgramReach.Area area) {
        return area.spheres().stream().anyMatch(sphere -> StructureQueries.proximity(level(), reference.reference(), sphere.center())
                .filter(hit -> hit.runtimeId().equals(reference.runtimeId()) && hit.distance() <= sphere.radius())
                .isPresent());
    }

    @Override public Optional<StructureBlockSummary> structureContents(ProgramStructureReference reference) {
        try (var profile = ProgramQueryProfiling.begin(STRUCTURE_CONTENTS)) {
            if (!isStructureValid(reference)) { profile.count(UNAVAILABLE, 1); return Optional.empty(); }
            var result = StructureSpaces.resolve(level().getServer(), reference.reference()).filter(reference::matches)
                    .flatMap(handle -> handle.world().summarize(4_096));
            profile.count(result.isPresent() ? COMPLETE : UNAVAILABLE, 1);
            return result;
        }
    }

    @Override public Optional<ProgramStructureSource> structureSource(ProgramStructureReference reference) {
        if (!isStructureValid(reference)
                || !LiveStructureProvenance.healthy(level().getServer())) return Optional.empty();
        var metadata = LiveStructureProvenance.metadata(level().getServer(), reference.reference());
        return Optional.of(new ProgramStructureSource(metadata,
                metadata.flatMap(StructureProvenance.Metadata::ownerId)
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
        return entitiesAround(center, radius, entity -> true);
    }

    @Override
    public List<?> entitiesAround(ProgramWorldPosition center, double radius, Predicate<Entity> accepts) {
        try (var profile = ProgramQueryProfiling.begin(ENTITIES_AROUND)) {
            var area = queryArea.get();
            var projected = canProject();
            var origin = projected ? requireLoadedSameDimensionPosition(center) : requireLocalPosition(center, area);
            var boundedRadius = projected ? requireNonNegativeFinite(radius) : requireRange(radius, area);
            var localRadius = projected ? Math.min(boundedRadius, Math.max(ProjectedQuery.SEARCH_LIMIT, area.maximumRadius())) : boundedRadius;
            var counts = profile.enabled() ? new int[2] : null;
            var candidates = new ArrayList<Entity>(SpatialSelection.local(
                            player,
                            new AABB(origin, origin).inflate(localRadius),
                            accepts,
                            entity -> {
                                if (counts != null) counts[0]++;
                                var accepted = entity.isAlive()
                                    && !entity.isRemoved()
                                    && !entity.isSpectator()
                                    && !(entity instanceof ErosionFragment)
                                    && perceives(entity)
                                    && !PvpSetting.shouldPrevent(player, entity)
                                    && isWithinRadius(origin, entity.position(), localRadius)
                                    && permitsPoint(level(), area, entity.position());
                                if (counts != null && accepted) counts[1]++;
                                return accepted;
                            }
                    ));
            if (projected && boundedRadius > localRadius) {
                int cap = Math.max(maximumResults * 4, ProgramProjectionIndex.DISTANT_VISITS);
                ProgramProjectionIndex.distant(player, level(), origin, localRadius, boundedRadius, entity -> {
                    if (counts != null) counts[0]++;
                    var accepted = entity != player
                            && entity.isAlive()
                            && !entity.isRemoved()
                            && !entity.isSpectator()
                            && !(entity instanceof ErosionFragment)
                            && accepts.test(entity)
                            && perceives(entity)
                            && !PvpSetting.shouldPrevent(player, entity)
                            && permitsPoint(level(), area, entity.position());
                    if (accepted) {
                        candidates.add(entity);
                        if (counts != null) counts[1]++;
                    }
                    return candidates.size() < cap;
                });
            }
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
        var area = queryArea.get();
        var projected = canProject();
        var start = projected ? requireLoadedSameDimensionPosition(origin) : requireLocalPosition(origin, area);
        var distance = projected
                ? Math.min(requireNonNegativeFinite(maximumDistance), ProjectedQuery.RAY_LIMIT)
                : requireRange(maximumDistance, area);
        var end = projected
                ? start.add(normalized(direction).scale(distance))
                : area.rayEnd(start, normalized(direction), distance);
        // Match the crosshair even for selectable blocks without collision, such as redstone dust.
        var hit = WorldBlockTargets.clip(player, start, end, ClipContext.Block.OUTLINE);
        var block = hit.terrainBlock();
        if (block == null || hit.normal() == null || !permitsPoint(level(), area, Vec3.atCenterOf(block))) {
            return Optional.empty();
        }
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
        var look = entity == player ? ProgramSight.direction(player) : entity.getViewVector(1.0f);
        if (!finiteNonZero(look)) return Optional.empty();
        var area = queryArea.get();
        var projected = canProject();
        var distance = projected
                ? Math.min(requireNonNegativeFinite(maximumDistance), ProjectedQuery.RAY_LIMIT)
                : requireRange(maximumDistance, area);
        var eye = entity == player ? ProgramSight.eye(player) : entity.getEyePosition();
        return clipNormal(entity, eye, look, distance, area, projected);
    }

    @Override
    public Optional<ProgramDirection> raycastBlockNormal(
            ProgramWorldPosition origin,
            ProgramDirection direction,
            double maximumDistance
    ) {
        var area = queryArea.get();
        var projected = canProject();
        return clipNormal(
                player,
                projected ? requireLoadedSameDimensionPosition(origin) : requireLocalPosition(origin, area),
                normalized(direction),
                projected
                        ? Math.min(requireNonNegativeFinite(maximumDistance), ProjectedQuery.RAY_LIMIT)
                        : requireRange(maximumDistance, area),
                area,
                projected
        );
    }

    @Override
    public Optional<Object> raycastEntity(
            ProgramWorldPosition origin,
            ProgramDirection direction,
            double maximumDistance
    ) {
        var area = queryArea.get();
        var projected = canProject();
        var start = projected ? requireLoadedSameDimensionPosition(origin) : requireLocalPosition(origin, area);
        var distance = projected
                ? Math.min(requireNonNegativeFinite(maximumDistance), ProjectedQuery.RAY_LIMIT)
                : requireRange(maximumDistance, area);
        var unit = normalized(direction);
        var fullEnd = projected ? start.add(unit.scale(distance)) : area.rayEnd(start, unit, distance);
        var stop = WorldBlockTargets.clip(player, start, fullEnd, ClipContext.Block.COLLIDER).position();
        if (!projected) {
            var hit = ProjectileUtil.getEntityHitResult(
                    level(),
                    player,
                    start,
                    stop,
                    new AABB(start, stop).inflate(1.0),
                    entity -> entity != player
                            && entity.isAlive()
                            && !entity.isRemoved()
                            && !entity.isSpectator()
                            && perceives(entity)
                            && !PvpSetting.shouldPrevent(player, entity)
                            && entity.isPickable()
                            && area.contains(entity.position()),
                    0.3f
            );
            return hit == null ? Optional.empty() : Optional.of(hit.getEntity());
        }
        int steps = Math.max(1, (int) Math.ceil(start.distanceTo(stop) / 32.0));
        for (int i = 0; i < steps; i++) {
            var a = start.lerp(stop, (double) i / steps);
            var b = start.lerp(stop, (double) (i + 1) / steps);
            var hit = ProjectileUtil.getEntityHitResult(
                    level(),
                    player,
                    a,
                    b,
                    new AABB(a, b).inflate(1.0),
                    entity -> entity != player
                            && entity.isAlive()
                            && !entity.isRemoved()
                            && !entity.isSpectator()
                            && perceives(entity)
                            && !PvpSetting.shouldPrevent(player, entity)
                            && entity.isPickable()
                            && permitsPoint(level(), area, entity.position()),
                    0.3f
            );
            if (hit != null) return Optional.of(hit.getEntity());
        }
        return Optional.empty();
    }

    public Vec3 requireLocalPosition(ProgramWorldPosition position) {
        return requireLocalPosition(position, queryArea.get());
    }

    private Vec3 requireLocalPosition(ProgramWorldPosition position, ProgramReach.Area area) {
        var value = requireSameDimensionPosition(position);
        if (!area.contains(value)) {
            throw new IllegalArgumentException("Query origin is outside the allowed area");
        }
        return value;
    }

    /** Coordinates for explicit long-range actions; the caller owns the skill-specific bound. */
    public Vec3 requireSameDimensionPosition(ProgramWorldPosition position) {
        Objects.requireNonNull(position, "position");
        if (!position.dimension().equals(level().dimension().identifier())) {
            throw new IllegalArgumentException("Position is in another dimension");
        }
        var value = new Vec3(position.x(), position.y(), position.z());
        if (!finite(value)) throw new IllegalArgumentException("Position is not finite");
        return value;
    }

    public boolean sameUsableLevel(Entity entity) {
        return entity.level() == level() && entity.isAlive() && !entity.isRemoved();
    }

    private boolean sameQueryableEntity(Entity entity) {
        return sameUsableLevel(entity) && queryArea.get().contains(entity.position())
                || entity.level() instanceof ServerLevel level
                && ProgramProjection.targetAny(player, level, entity.position(), entity) != null;
    }

    private boolean canProject() {
        return ProgramSpacePolicy.canProject(player);
    }

    private boolean permitsPoint(ServerLevel level, ProgramReach.Area area, Vec3 point) {
        if (level == level() && area.contains(point)) return true;
        if (!canProject()) return false;
        var pos = BlockPos.containing(point);
        return ProgramProjection.loaded(level, pos) != null && level.mayInteract(player, pos);
    }

    private boolean structurePermittedProjected(Vec3 point) {
        var pos = BlockPos.containing(point);
        return ProgramProjection.loaded(level(), pos) != null && level().mayInteract(player, pos);
    }

    private Vec3 requireLoadedSameDimensionPosition(ProgramWorldPosition position) {
        var value = requireSameDimensionPosition(position);
        var pos = BlockPos.containing(value);
        if (ProgramProjection.loaded(level(), pos) == null || !level().mayInteract(player, pos)) {
            throw new IllegalArgumentException("Query origin is outside the allowed area");
        }
        return value;
    }

    private static double requireNonNegativeFinite(double range) {
        if (!Double.isFinite(range) || range < 0.0) {
            throw new IllegalArgumentException("Query range is outside the allowed limit");
        }
        return range;
    }

    private boolean perceives(Entity entity) {
        return !(entity instanceof LivingEntity living)
                || MentalPerceptionRuntime.decision(player, living) != PerceptionDecision.HIDDEN;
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

    /** End of a normalized ray limited by both its explicit length and the caster's range sphere. */
    static Vec3 rayEnd(Vec3 caster, Vec3 start, Vec3 unitDirection, double length, double range) {
        var offset = start.subtract(caster);
        var projection = offset.dot(unitDirection);
        var discriminant = projection * projection + range * range - offset.lengthSqr();
        var exit = discriminant < 0 ? 0 : Math.max(0, -projection + Math.sqrt(discriminant));
        return start.add(unitDirection.scale(Math.min(length, exit)));
    }

    private ProgramWorldPosition worldPosition(Vec3 position) {
        return new ProgramWorldPosition(
                level().dimension().identifier(), position.x, position.y, position.z);
    }

    private static double requireRange(double range, ProgramReach.Area area) {
        if (!Double.isFinite(range) || range < 0.0 || range > area.maximumRadius()) {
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

    private Optional<ProgramDirection> clipNormal(
            Entity source,
            Vec3 start,
            Vec3 direction,
            double distance,
            ProgramReach.Area area,
            boolean projected
    ) {
        if (!(source.level() instanceof ServerLevel sourceLevel)) return Optional.empty();
        if (!permitsPoint(sourceLevel, area, start)) return Optional.empty();
        var end = projected
                ? start.add(direction.normalize().scale(distance))
                : area.rayEnd(start, direction.normalize(), distance);
        var hit = WorldBlockTargets.clip(sourceLevel, source, start, end, ClipContext.Block.OUTLINE);
        if (hit.normal() == null) return Optional.empty();
        if (hit.terrainBlock() != null && !permitsPoint(sourceLevel, area, Vec3.atCenterOf(hit.terrainBlock()))) {
            return Optional.empty();
        }
        return Optional.of(new ProgramDirection(hit.normal().x, hit.normal().y, hit.normal().z));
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
