package org.academy.internal.common.erosion;

import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.erosion.LivingErosion.BeamContact;
import org.joml.Quaternionf;

import java.util.*;

public final class ZombieErosion {
    public static final Codec<Map<Part, MaterialGrid>> CODEC = Codec.unboundedMap(
            Codec.STRING.xmap(Part::valueOf, Part::name), MaterialGrid.CODEC);
    public static final List<Part> PARTS = List.of(Part.values());
    private ZombieErosion() {
    }

    public static boolean supported(Entity entity) {
        return entity.getType() == EntityTypes.ZOMBIE && entity instanceof Zombie z && !z.isBaby();
    }

    private static Pose pose(Zombie z, Part part) {
        float angle = (float) Math.PI / 180;
        var base = new Quaternionf().rotateY((180 - z.yBodyRot) * angle).rotateZ((float) Math.PI);
        var rot = new Quaternionf(base);
        if (part == Part.HEAD) rot.rotateY((z.getYHeadRot() - z.yBodyRot) * angle).rotateX(z.getXRot() * angle);
        if (part == Part.RIGHT_ARM || part == Part.LEFT_ARM) {
            int side = part == Part.RIGHT_ARM ? 1 : -1;
            double attack = z.getSwingAnimation(1), swing = Math.sin(attack * Math.PI);
            float pitch = (float) (-Math.PI / (z.isAggressive() ? 1.5 : 2.25) + swing * 1.2
                    - Math.sin((1 - (1 - attack) * (1 - attack)) * Math.PI) * .4 + side * Math.sin(z.tickCount * .067) * .05);
            rot.rotateZ((float) (side * (Math.cos(z.tickCount * .09) * .05 + .05)))
                    .rotateY((float) (-side * (.1 - swing * .6))).rotateX(pitch);
        }
        if (part == Part.RIGHT_LEG || part == Part.LEFT_LEG) {
            rot.rotateX((float) (Math.cos(z.walkAnimation.position() * .6662 + (part == Part.LEFT_LEG ? Math.PI : 0))
                    * 1.4 * z.walkAnimation.speed(1)));
        }
        double scale = z.getScale();
        var anchor = z.position().add(new Vec3(base.transform(part.pivot.add(0, -1.501, 0).scale(scale).toVector3f())));
        return new Pose(anchor.add(new Vec3(rot.transform(part.minimum.scale(scale).toVector3f()))), rot, part.size.scale(scale));
    }

    public static void hit(ServerLevel level, Zombie zombie, Vec3 start, Vec3 end, float radius) {
        if (!supported(zombie)) return;
        var old = zombie.hasData(AttachmentTypes.ZOMBIE_EROSION) ? zombie.getData(AttachmentTypes.ZOMBIE_EROSION) : Map.<Part, MaterialGrid>of();
        var grids = new EnumMap<Part, MaterialGrid>(Part.class);
        grids.putAll(old);
        for (var part : PARTS) {
            var pose = pose(zombie, part);
            var before = grids.getOrDefault(part, MaterialGrid.FULL);
            var after = before.melt(pose.local(start), pose.local(end), radius, new AABB(Vec3.ZERO, pose.size),
                    MaterialGrid.FULL, level.getGameTime());
            if (after != before) grids.put(part, after);
        }
        if (grids.equals(old)) return;
        var torso = grids.getOrDefault(Part.BODY, MaterialGrid.FULL);
        var core = torso.components().stream().max(Comparator.comparingInt(MaterialGrid::count)).orElse(MaterialGrid.EMPTY);
        for (var part : PARTS) {
            var pose = pose(zombie, part);
            var grid = grids.getOrDefault(part, MaterialGrid.FULL);
            for (var component : grid.components()) {
                if (part == Part.BODY ? component == core : attached(part, component, core)) continue;
                var piece = new ErosionFragment.Piece(Vec3.ZERO, pose.size, pose.rotation, Blocks.AIR.defaultBlockState(),
                        part.ordinal(), component.withHeat(grid.heat()));
                if (ErosionFragment.spawn(level, pose.origin, List.of(piece), zombie.getDeltaMovement(), 0))
                    grid = grid.subtract(component).withHeat(grid.heat());
            }
            if (grid != MaterialGrid.FULL) grids.put(part, grid);
        }
        zombie.setData(AttachmentTypes.ZOMBIE_EROSION, Map.copyOf(grids));
    }

    private static boolean attached(Part part, MaterialGrid component, MaterialGrid torso) {
        for (int offset = 0; offset < 16; offset++)
            for (int z = 0; z < 16; z++) {
                boolean connects = switch (part) {
                    case HEAD ->
                            z >= 4 && z < 12 && component.solid(offset, 15, z) && torso.solid(offset, 0, (z - 4) * 2);
                    case RIGHT_LEG, LEFT_LEG ->
                            component.solid(offset, 0, z) && torso.solid((part == Part.LEFT_LEG ? 8 : 0) + offset / 2, 15, z);
                    case RIGHT_ARM -> offset < 5 && component.solid(15, offset, z) && torso.solid(0, offset, z);
                    case LEFT_ARM -> offset < 5 && component.solid(0, offset, z) && torso.solid(15, offset, z);
                    default -> false;
                };
                if (connects) return true;
            }
        return false;
    }

    static Vec3 aimPoint(Zombie zombie) {
        var wounds = zombie.getData(AttachmentTypes.ZOMBIE_EROSION);
        for (var part : PARTS) {
            var grid = wounds.getOrDefault(part, MaterialGrid.FULL);
            if (grid.count() > 0) return pose(zombie, part).world(LivingErosion.nearestSolid(grid));
        }
        return zombie.getBoundingBox().getCenter();
    }

    static BeamContact beamContact(Zombie zombie, Vec3 start, Vec3 end, float radius) {
        var wounds = zombie.getData(AttachmentTypes.ZOMBIE_EROSION);
        var contact = BeamContact.EMPTY;
        for (var part : PARTS) {
            var grid = wounds.getOrDefault(part, MaterialGrid.FULL);
            if (grid.count() == 0) continue;
            contact = BeamContact.GAP;
            var pose = pose(zombie, part);
            if (grid.touchesBeam(pose.local(start), pose.local(end), radius, new AABB(Vec3.ZERO, pose.size)))
                return BeamContact.SOLID;
        }
        return contact;
    }

    public static Optional<Vec3> trace(Zombie zombie, Vec3 from, Vec3 to, double radius) {
        var wounds = zombie.getData(AttachmentTypes.ZOMBIE_EROSION);
        double nearest = Double.POSITIVE_INFINITY;
        Vec3 hit = null;
        for (var part : PARTS) {
            var grid = wounds.getOrDefault(part, MaterialGrid.FULL);
            if (grid.count() == 0) continue;
            var pose = pose(zombie, part);
            var a = pose.unit(from);
            if (grid.solid((int) Math.floor(a.x * 16), (int) Math.floor(a.y * 16), (int) Math.floor(a.z * 16)))
                return Optional.of(from);
            var result = grid.sweptShape(ProjectileClearance.normalized(radius, pose.size)).clip(a, pose.unit(to), BlockPos.ZERO);
            if (result == null) continue;
            var p = pose.world(result.getLocation());
            double distance = from.distanceToSqr(p);
            if (distance < nearest) {
                nearest = distance;
                hit = p;
            }
        }
        return Optional.ofNullable(hit);
    }

    public enum Part {
        BODY(0, 0, 0, -4, 0, -2, 8, 12, 4), HEAD(0, 0, 0, -4, -8, -4, 8, 8, 8),
        RIGHT_ARM(-5, 2, 0, -3, -2, -2, 4, 12, 4), LEFT_ARM(5, 2, 0, -1, -2, -2, 4, 12, 4),
        RIGHT_LEG(-1.9, 12, 0, -2, 0, -2, 4, 12, 4), LEFT_LEG(1.9, 12, 0, -2, 0, -2, 4, 12, 4);
        final Vec3 pivot, minimum, size;

        Part(double x, double y, double z, double a, double b, double c, double w, double h, double d) {
            pivot = new Vec3(x, y, z).scale(1 / 16.);
            minimum = new Vec3(a, b, c).scale(1 / 16.);
            size = new Vec3(w, h, d).scale(1 / 16.);
        }
    }

    private record Pose(Vec3 origin, Quaternionf rotation, Vec3 size) {
        Vec3 world(Vec3 unit) {
            return origin.add(new Vec3(rotation.transform(unit.multiply(size).toVector3f())));
        }

        Vec3 local(Vec3 world) {
            return new Vec3(rotation.transformInverse(world.subtract(origin).toVector3f()));
        }

        Vec3 unit(Vec3 world) {
            var p = local(world);
            return new Vec3(p.x / size.x, p.y / size.y, p.z / size.z);
        }
    }
}
