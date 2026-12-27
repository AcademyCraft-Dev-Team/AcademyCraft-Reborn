package org.academy.internal.common.ability.program;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.program.ProgramActionFailure;
import org.academy.api.common.ability.program.ProgramRuntime;
import org.academy.api.common.ability.program.ProgramVmDiagnostic;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.api.server.ability.program.PrecisionOperationAreas;
import org.academy.api.server.ability.program.PrecisionOperationAreas.Sphere;
import org.academy.api.server.ability.program.PrecisionOperationAreas.Use;
import org.academy.api.server.ability.program.ProgramSpacePolicy;
import org.academy.internal.server.ability.AbilitySystemServer;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.function.Predicate;

public record ProgramReach(ServerPlayer player, ResourceLocation category, Use use) implements ProgramRuntime.Reach {
    public static ProgramReach query(ServerPlayer player, ResourceLocation category) {
        return new ProgramReach(player, category, Use.QUERY);
    }

    public static ProgramReach query(ServerPlayer player) {
        return query(player, AbilitySystemServer.getSystem(player).getPlayerAbilityCategory(player.getUUID()).getKey());
    }

    public static ProgramReach action(ServerPlayer player, ResourceLocation category) {
        return new ProgramReach(player, category, Use.ACTION);
    }

    public static ProgramReach action(ServerPlayer player) {
        return action(player, AbilitySystemServer.getSystem(player).getPlayerAbilityCategory(player.getUUID()).getKey());
    }

    public Area resolve() {
        return new Area(PrecisionOperationAreas.resolve(player, category, use));
    }

    public double playerRadius() {
        return PrecisionOperationAreas.playerRadius(player, category, use);
    }

    public boolean contains(Vec3 point) {
        return resolve().contains(point);
    }

    public boolean canProject() {
        return ProgramSpacePolicy.canProject(player);
    }

    public boolean permitsPoint(ServerLevel level, Vec3 point) {
        if (!Double.isFinite(point.lengthSqr())) return false;
        if (level == player.serverLevel() && resolve().contains(point)) return true;
        var pos = BlockPos.containing(point);
        return ProgramSpacePolicy.canProject(player)
                && ProgramProjection.loaded(level, pos) != null
                && level.mayInteract(player, pos);
    }

    public boolean permitsPoint(Vec3 point) {
        return permitsPoint(player.serverLevel(), point);
    }

    public boolean permitsArea(ServerLevel level, AABB bounds) {
        if (level == player.serverLevel() && resolve().intersects(bounds)) return true;
        var center = BlockPos.containing(bounds.getCenter());
        return ProgramSpacePolicy.canProject(player)
                && ProgramProjection.loadedArea(level, bounds)
                && level.mayInteract(player, center);
    }

    public @Nullable ProgramProjection projection(ProgramWorldPosition address) {
        if (!ProgramProjection.remote(player, address, resolve())) return null;
        if (!ProgramSpacePolicy.canProject(player)) {
            throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_OUT_OF_RANGE, "position",
                    Double.toString(playerRadius()));
        }
        return ProgramProjection.requirePoint(player, address);
    }

    public boolean permitsStep(Vec3 from, Vec3 to) {
        return resolve().permitsStep(from, to);
    }

    public record Area(List<Sphere> spheres) implements ProgramRuntime.Range {
        public Area {
            spheres = List.copyOf(spheres);
        }

        public boolean contains(Vec3 point) {
            return contains(point, Double.POSITIVE_INFINITY);
        }

        public boolean contains(Vec3 point, double maximumRadius) {
            for (var sphere : spheres) {
                var radius = Math.min(sphere.radius(), maximumRadius);
                if (point.distanceToSqr(sphere.center()) <= radius * radius) return true;
            }
            return false;
        }

        public boolean intersects(AABB bounds) {
            return spheres.stream().anyMatch(sphere -> sphere.intersects(bounds));
        }

        public boolean permitsStep(Vec3 from, Vec3 to) {
            double distance = from.distanceToSqr(to);
            return spheres.stream().anyMatch(sphere -> sphere.contains(from) && sphere.contains(to)
                    && distance <= sphere.radius() * sphere.radius());
        }

        public double maximumRadius() {
            return spheres.stream().mapToDouble(Sphere::radius).max().orElseThrow();
        }

        public <T extends Entity> List<T> entities(ServerPlayer player, Class<T> type, double radius, Predicate<T> filter) {
            return spheres.stream().flatMap(sphere -> {
                var center = sphere.center();
                var distance = Math.min(sphere.radius(), radius);
                return player.serverLevel().getEntitiesOfClass(type, new AABB(center, center).inflate(distance),
                        entity -> entity != player && entity.position().distanceToSqr(center) <= distance * distance
                                && filter.test(entity)).stream();
            }).distinct().toList();
        }

        public Vec3 rayEnd(Vec3 start, Vec3 direction, double length) {
            double furthest = 0.0;
            for (var sphere : spheres) {
                if (!sphere.contains(start)) continue;
                var end = ServerProgramTargetResolver.rayEnd(sphere.center(), start, direction, length, sphere.radius());
                furthest = Math.max(furthest, end.distanceToSqr(start));
            }
            return start.add(direction.scale(Math.sqrt(furthest)));
        }
    }
}
