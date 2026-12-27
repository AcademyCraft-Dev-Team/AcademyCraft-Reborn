package org.academy.internal.common.ability.program;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramVector;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.api.common.entitycontrol.MentalPerceptionApi;
import org.academy.api.common.entitycontrol.PerceptionDecision;
import org.academy.api.server.ability.WorldBlockTargets;
import org.academy.internal.common.erosion.ErosionFragment;
import org.academy.internal.common.world.damagesource.PvpSetting;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import static net.minecraft.util.AbortableIterationConsumer.Continuation.ABORT;
import static net.minecraft.util.AbortableIterationConsumer.Continuation.CONTINUE;

final class ProjectedQuery {
    static final double SEARCH_LIMIT = 128;
    static final double RAY_LIMIT = 4095;

    private ProjectedQuery() {}

    static ProgramFactor block(ProgramVmContext context, ServerPlayer actor, ServerLevel level,
                               ProgramVector vector, ProgramReach.Area area) {
        var address = vector.position(level.dimension().location());
        if (!ProgramProjection.remote(actor, address, area)) return new ProgramFactor.Vector(vector);
        var point = ProgramProjection.at(actor, address);
        return point == null ? ProgramFactor.Empty.INSTANCE : ProgramProjection.handles(context).issue(point);
    }

    private static ProgramFactor entity(ProgramVmContext context, ServerPlayer actor, ServerLevel level,
                                        Entity entity, ProgramReach.Area area) {
        if (entity == actor || !entity.isAlive() || entity.isRemoved() || entity.isSpectator()
                || entity instanceof ErosionFragment
                || ProgramProjection.loaded(level, entity.blockPosition()) == null) return ProgramFactor.Empty.INSTANCE;
        if (level == actor.serverLevel() && area.contains(entity.position())) {
            if (PvpSetting.shouldPrevent(actor, entity) || entity instanceof LivingEntity living
                    && MentalPerceptionApi.perceptionDecision(actor, living)
                    == PerceptionDecision.HIDDEN) return ProgramFactor.Empty.INSTANCE;
            return new ProgramFactor.Entity(entity.getUUID());
        }
        return ProgramProjection.entityFactor(context, actor, level, entity.position(), entity);
    }

    static List<ProgramFactor> near(ProgramVmContext context, ServerPlayer actor, ProgramWorldPosition center,
                                    double radius, ProgramReach.Area area, Predicate<Entity> filter) {
        var point = ProgramProjection.requirePoint(actor, center);
        var origin = point.origin();
        var level = point.level();
        var type = filter instanceof SpatialSelection selection ? selection.entityClass() : Entity.class;
        if (type == Player.class) {
            return players(context, actor, level, area, e -> origin.distanceToSqr(e.position()) <= radius * radius && filter.test(e));
        }
        var localRadius = Math.min(radius, Math.max(SEARCH_LIMIT, area.maximumRadius()));
        var results = entities(context, actor, level, new AABB(origin, origin).inflate(localRadius), area, type,
                e -> origin.distanceToSqr(e.position()) <= localRadius * localRadius && filter.test(e));
        if (radius > localRadius && results.size() < ProgramProjectionIndex.RESULT_LIMIT) {
            ProgramProjectionIndex.distant(actor, level, origin, localRadius, radius, type, candidate -> {
                if (filter.test(candidate)) {
                    var factor = entity(context, actor, level, candidate, area);
                    if (factor != ProgramFactor.Empty.INSTANCE) results.add(factor);
                }
                return results.size() < ProgramProjectionIndex.RESULT_LIMIT;
            });
        }
        return results;
    }

    private static List<ProgramFactor> players(ProgramVmContext context, ServerPlayer actor, ServerLevel level,
                                                ProgramReach.Area area, Predicate<Entity> filter) {
        var results = new ArrayList<ProgramFactor>();
        for (var player : level.players()) {
            if (!ProgramProjectionIndex.take(actor)) break;
            if (!filter.test(player)) continue;
            var value = entity(context, actor, level, player, area);
            if (value != ProgramFactor.Empty.INSTANCE) results.add(value);
            if (results.size() == ProgramProjectionIndex.RESULT_LIMIT) break;
        }
        return results;
    }

    static List<ProgramFactor> entities(ProgramVmContext context, ServerPlayer actor, ServerLevel level, AABB box,
                                        ProgramReach.Area area, Class<? extends Entity> type, Predicate<Entity> filter) {
        if (type == Player.class) return players(context, actor, level, area, filter);
        var results = new ArrayList<ProgramFactor>();
        level.getEntities().get(EntityTypeTest.forClass(type), box.inflate(1e-7), entity -> {
            if (!ProgramProjectionIndex.take(actor)) return ABORT;
            if (!filter.test(entity)) return CONTINUE;
            var value = entity(context, actor, level, entity, area);
            if (value != ProgramFactor.Empty.INSTANCE) results.add(value);
            return results.size() == ProgramProjectionIndex.RESULT_LIMIT ? ABORT : CONTINUE;
        });
        return results;
    }

    static ProgramFactor ray(ProgramVmContext context, ServerPlayer actor, ProgramWorldPosition address,
                             ProgramDirection direction, double radius, String kind, ProgramReach.Area area,
                             boolean projected) {
        var level = projected ? ProgramProjection.requirePoint(actor, address).level() : actor.serverLevel();
        var start = new Vec3(address.x(), address.y(), address.z());
        var end = start.add(new Vec3(direction.x(), direction.y(), direction.z()).normalize().scale(radius));
        var terrain = WorldBlockTargets.clip(level, actor.serverLevel() == level ? actor : null, start, end,
                kind.equals("block") ? ClipContext.Block.OUTLINE : ClipContext.Block.COLLIDER);
        if (kind.equals("block")) {
            BlockPos hit = terrain.terrainBlock();
            if (hit == null || terrain.normal() == null || !projected && !area.contains(Vec3.atCenterOf(hit))) {
                return ProgramFactor.Empty.INSTANCE;
            }
            return block(context, actor, level, new ProgramVector(hit.getX() + .5, hit.getY() + .5, hit.getZ() + .5), area);
        }

        var stop = terrain.position();
        int steps = Math.max(1, (int) Math.ceil(start.distanceTo(stop) / 32));
        for (int i = 0; i < steps; i++) {
            var a = start.lerp(stop, (double) i / steps);
            var b = start.lerp(stop, (double) (i + 1) / steps);
            var closest = new Object() {
                double distance = Double.POSITIVE_INFINITY;
                ProgramFactor result = ProgramFactor.Empty.INSTANCE;
                boolean exhausted;
            };
            level.getEntities().get(EntityTypeTest.forClass(Entity.class), new AABB(a, b).inflate(1), candidate -> {
                if (projected && !ProgramProjectionIndex.take(actor)) {
                    closest.exhausted = true;
                    return ABORT;
                }
                if (!candidate.isPickable() || !projected && !area.contains(candidate.position())) return CONTINUE;
                var bounds = candidate.getBoundingBox().inflate(.3);
                var hit = bounds.contains(a) ? a : bounds.clip(a, b).orElse(null);
                if (hit == null || a.distanceToSqr(hit) >= closest.distance) return CONTINUE;
                var factor = entity(context, actor, level, candidate, area);
                if (factor != ProgramFactor.Empty.INSTANCE) {
                    closest.distance = a.distanceToSqr(hit);
                    closest.result = factor;
                }
                return CONTINUE;
            });
            if (closest.exhausted) return ProgramFactor.Empty.INSTANCE;
            if (closest.result != ProgramFactor.Empty.INSTANCE) return closest.result;
        }
        return ProgramFactor.Empty.INSTANCE;
    }
}
