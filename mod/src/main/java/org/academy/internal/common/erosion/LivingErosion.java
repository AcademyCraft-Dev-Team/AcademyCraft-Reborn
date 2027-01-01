package org.academy.internal.common.erosion;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.geometry.EntityMaterialProfiles;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.joml.Quaternionf;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

public final class LivingErosion {
    private LivingErosion() {
    }

    public static void hit(ServerLevel level, LivingEntity entity, Vec3 start, Vec3 end, float radius) {
        if (entity instanceof Player || entity.isRemoved() || entity.getBbWidth() <= 0 || entity.getBbHeight() <= 0)
            return;
        if (entity instanceof Zombie zombie && ZombieErosion.supported(zombie)) {
            ZombieErosion.hit(level, zombie, start, end, radius);
            return;
        }
        var frame = Frame.of(entity, 1);
        var previous = entity.getExistingDataOrNull(AttachmentTypes.LIVING_EROSION.get());
        var original = EntityMaterialProfiles.original(entity);
        var grid = previous == null ? original : previous;
        var remaining = grid.melt(frame.unit(start.subtract(entity.position())).multiply(frame.size),
                frame.unit(end.subtract(entity.position())).multiply(frame.size), radius, new AABB(Vec3.ZERO, frame.size),
                original, level.getGameTime());
        if (grid == remaining) return;
        var parts = remaining.components();
        var core = parts.stream().max(Comparator.comparingInt(MaterialGrid::count)).orElse(MaterialGrid.EMPTY);
        for (var part : parts) {
            if (part == core) continue;
            var source = new ErosionFragment.Source(entity.getUUID(), BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()));
            var piece = new ErosionFragment.Piece(Vec3.ZERO, frame.size, new Quaternionf().rotationY(-frame.yaw * Mth.DEG_TO_RAD),
                    Blocks.AIR.defaultBlockState(), -1, part.withHeat(remaining.heat()), Optional.of(source));
            if (ErosionFragment.spawn(level, entity.position().add(frame.offset(Vec3.ZERO)), List.of(piece), entity.getDeltaMovement(), 0))
                remaining = remaining.subtract(part).withHeat(remaining.heat());
        }
        entity.setData(AttachmentTypes.LIVING_EROSION, remaining);
    }

    public static Optional<Vec3> trace(LivingEntity entity, MaterialGrid grid, Vec3 from, Vec3 to, double radius) {
        if (grid.count() == 0) return Optional.empty();
        var frame = Frame.of(entity, 1);
        var a = frame.unit(from.subtract(entity.position()));
        var b = frame.unit(to.subtract(entity.position()));
        var shape = grid.sweptShape(ProjectileClearance.normalized(radius, frame.size));
        var hit = shape.clip(a, b, BlockPos.ZERO);
        return hit == null ? Optional.empty() : Optional.of(frame.offset(hit.getLocation()).add(entity.position()));
    }

    public static Vec3 aimPoint(LivingEntity entity) {
        if (entity instanceof Zombie zombie && ZombieErosion.supported(zombie)
                && zombie.hasData(AttachmentTypes.ZOMBIE_EROSION)) {
            return ZombieErosion.aimPoint(zombie);
        }
        var grid = entity.getExistingDataOrNull(AttachmentTypes.LIVING_EROSION.get());
        if (grid == null || grid.count() == 0) return entity.getBoundingBox().getCenter();
        return entity.position().add(Frame.of(entity, 1).offset(nearestSolid(grid)));
    }

    static Vec3 nearestSolid(MaterialGrid grid) {
        var best = Vec3.ZERO;
        var distance = Integer.MAX_VALUE;
        var size = MaterialGrid.SIZE;
        for (int y = 0; y < size; y++) {
            int dy = 2 * y + 1 - size;
            for (int x = 0; x < size; x++) {
                int dx = 2 * x + 1 - size;
                for (int z = 0; z < size; z++) {
                    int dz = 2 * z + 1 - size;
                    int d = dx * dx + dy * dy + dz * dz;
                    if (d < distance && grid.solid(x, y, z)) {
                        best = new Vec3((x + .5) / size, (y + .5) / size, (z + .5) / size);
                        distance = d;
                    }
                }
            }
        }
        return best;
    }

    public static boolean allowsBeamDamage(LivingEntity entity, Vec3 start, Vec3 end, float radius) {
        return beamContact(entity, start, end, radius) != BeamContact.GAP;
    }

    public static boolean contacts(LivingEntity entity, Vec3 start, Vec3 end, float radius) {
        return beamContact(entity, start, end, radius) == BeamContact.SOLID;
    }

    private static BeamContact beamContact(LivingEntity entity, Vec3 start, Vec3 end, float radius) {
        if (entity instanceof Zombie zombie && ZombieErosion.supported(zombie)
                && zombie.hasData(AttachmentTypes.ZOMBIE_EROSION)) {
            var contact = ZombieErosion.beamContact(zombie, start, end, radius);
            if (contact == BeamContact.GAP && entity.level() instanceof ServerLevel level)
                ZombieErosion.hit(level, zombie, start, end, radius);
            return contact;
        }
        var grid = entity.getExistingDataOrNull(AttachmentTypes.LIVING_EROSION.get());
        if (grid == null) return BeamContact.SOLID;
        if (grid.count() == 0) return BeamContact.EMPTY;
        var frame = Frame.of(entity, 1);
        var a = frame.unit(start.subtract(entity.position())).multiply(frame.size);
        var b = frame.unit(end.subtract(entity.position())).multiply(frame.size);
        var bounds = new AABB(Vec3.ZERO, frame.size);
        if (grid.touchesBeam(a, b, radius, bounds)) return BeamContact.SOLID;
        if (entity.level() instanceof ServerLevel level) {
            var reheated = grid.melt(a, b, radius, bounds, EntityMaterialProfiles.original(entity), level.getGameTime());
            if (reheated != grid) entity.setData(AttachmentTypes.LIVING_EROSION, reheated);
        }
        return BeamContact.GAP;
    }

    enum BeamContact {
        SOLID, GAP, EMPTY
    }

    public record Frame(Vec3 size, float yaw) {
        public static Frame of(LivingEntity entity, float partial) {
            return new Frame(new Vec3(entity.getBbWidth(), entity.getBbHeight(), entity.getBbWidth()),
                    Mth.rotLerp(partial, entity.yBodyRotO, entity.yBodyRot));
        }

        public Vec3 unit(Vec3 offset) {
            var p = offset.yRot(yaw * Mth.DEG_TO_RAD);
            return new Vec3(p.x / size.x + .5, p.y / size.y, p.z / size.z + .5);
        }

        public Vec3 offset(Vec3 unit) {
            return unit.subtract(.5, 0, .5).multiply(size).yRot(-yaw * Mth.DEG_TO_RAD);
        }
    }
}
