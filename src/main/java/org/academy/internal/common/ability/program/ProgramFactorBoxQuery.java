package org.academy.internal.common.ability.program;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramStructureReference;
import org.academy.api.common.ability.program.ProgramVector;
import org.academy.internal.common.structure.space.LoadedStructureProximity;
import org.academy.internal.common.world.damagesource.PvpSetting;

import java.util.ArrayList;
import java.util.List;

final class ProgramFactorBoxQuery {
    private static final int RESULT_LIMIT = ProgramFactor.Collection.MAX_MEMBERS;

    private ProgramFactorBoxQuery() {
    }

    static List<ProgramFactor> run(ServerPlayer player, String kind, boolean includeAir, ProgramVector first, ProgramVector second) {
        var radius = ProgramFactorSpatialNodes.queryLimit(player);
        var origin = player.position();
        var box = bounds(origin, radius, first, second);
        if (!player.isAlive() || player.isRemoved()) return List.of();
        return switch (kind) {
            case "entity" -> entities(player, box, radius);
            case "block" -> {
                var result = new ArrayList<ProgramFactor>();
                blocks(player, box, radius, false, result);
                if (includeAir && result.size() < RESULT_LIMIT) blocks(player, box, radius, true, result);
                yield result;
            }
            case "structure" -> LoadedStructureProximity.intersecting(player.level(), box, origin, radius).stream()
                    .limit(RESULT_LIMIT).map(hit -> (ProgramFactor) new ProgramFactor.Structure(
                            new ProgramStructureReference(hit.reference(), hit.runtimeId()))).toList();
            default -> throw new IllegalArgumentException("Unknown spatial target kind");
        };
    }

    static AABB bounds(Vec3 origin, double radius, ProgramVector first, ProgramVector second) {
        var from = new Vec3(first.x(), first.y(), first.z());
        var to = new Vec3(second.x(), second.y(), second.z());
        if (!ServerProgramTargetResolver.isWithinRadius(origin, from, radius)
                || !ServerProgramTargetResolver.isWithinRadius(origin, to, radius)) {
            throw new IllegalArgumentException("Query corner is outside the allowed area");
        }
        return new AABB(from, to);
    }

    static boolean contains(AABB box, Vec3 point) {
        return point.x >= box.minX && point.x <= box.maxX && point.y >= box.minY && point.y <= box.maxY
                && point.z >= box.minZ && point.z <= box.maxZ;
    }

    private static List<ProgramFactor> entities(ServerPlayer player, AABB box, double radius) {
        var candidates = player.level().getEntities(player, box.inflate(1.0E-7),
                entity -> entity.isAlive() && !entity.isRemoved() && !entity.isSpectator()
                        && contains(box, entity.position())
                        && ServerProgramTargetResolver.isWithinRadius(player.position(), entity.position(), radius)
                        && !PvpSetting.shouldPrevent(player, entity));
        return ProgramEntityTargetOrder.sortedLimit(candidates, RESULT_LIMIT, Entity::getUUID).stream()
                .map(entity -> (ProgramFactor) new ProgramFactor.Entity(entity.getUUID())).toList();
    }

    private static void blocks(ServerPlayer player, AABB box, double radius, boolean air, List<ProgramFactor> result) {
        var level = player.level();
        var minimum = BlockPos.containing(box.minX, box.minY, box.minZ);
        var maximum = BlockPos.containing(box.maxX, box.maxY, box.maxZ);
        var minimumY = Math.max(minimum.getY(), level.getMinY());
        var maximumY = Math.min(maximum.getY(), level.getMaxY() - 1);
        if (minimumY > maximumY) return;
        for (int chunkX = minimum.getX() >> 4; chunkX <= maximum.getX() >> 4; chunkX++) {
            for (int chunkZ = minimum.getZ() >> 4; chunkZ <= maximum.getZ() >> 4; chunkZ++) {
                var chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
                if (chunk == null) continue;
                var sections = chunk.getSections();
                int startX = Math.max(minimum.getX(), chunkX << 4);
                int endX = Math.min(maximum.getX(), (chunkX << 4) + 15);
                int startZ = Math.max(minimum.getZ(), chunkZ << 4);
                int endZ = Math.min(maximum.getZ(), (chunkZ << 4) + 15);
                for (int baseY = minimumY & ~15; baseY <= maximumY; baseY += 16) {
                    var section = sections[(baseY - level.getMinY()) >> 4];
                    boolean onlyAir = section.hasOnlyAir();
                    if (onlyAir && !air) continue;
                    for (int y = Math.max(baseY, minimumY); y <= Math.min(baseY + 15, maximumY); y++) {
                        for (int z = startZ; z <= endZ; z++) {
                            for (int x = startX; x <= endX; x++) {
                                if ((onlyAir || section.getBlockState(x & 15, y & 15, z & 15).isAir()) != air) continue;
                                var point = new Vec3(x + .5, y + .5, z + .5);
                                if (!ServerProgramTargetResolver.isWithinRadius(player.position(), point, radius)) continue;
                                result.add(new ProgramFactor.Vector(new ProgramVector(point.x, point.y, point.z)));
                                if (result.size() == RESULT_LIMIT) return;
                            }
                        }
                    }
                }
            }
        }
    }
}
