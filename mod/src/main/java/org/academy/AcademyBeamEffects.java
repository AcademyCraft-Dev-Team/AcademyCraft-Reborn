package org.academy;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.structure.upgrade.StructureDamage;
import org.academy.api.common.structure.upgrade.StructureDamages;
import org.academy.api.common.structure.upgrade.StructureDropHandler;
import org.academy.api.common.structure.upgrade.StructureOperation;
import org.academy.api.common.structure.upgrade.StructurePathDamage;
import org.academy.api.server.util.ServerPlayerUtil;
import org.academy.internal.common.erosion.LivingErosion;
import org.academy.internal.common.network.BeamMeltPacket;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkServer;

import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

public final class AcademyBeamEffects {
    private AcademyBeamEffects() {}

    public static double perforate(ServerLevel level, ServerPlayer actor, Vec3 start, Vec3 end, float radius, int tier) {
        return breakPath(level, actor, start, end, radius, tier, false, true, true, false, null);
    }

    public static double breakPath(ServerLevel level, ServerPlayer breaker, Vec3 start, Vec3 end, float radius,
                                   int tier, boolean drops, boolean particles, boolean canBlock, boolean simulate,
                                   @Nullable StructureDropHandler loot) {
        return tryBreakPath(level, breaker, start, end, radius, tier, drops, particles, canBlock, simulate, loot).orElse(0);
    }

    public static OptionalDouble tryBreakPath(ServerLevel level, ServerPlayer breaker, Vec3 start, Vec3 end, float radius,
                                              int tier, boolean drops, boolean particles, boolean canBlock, boolean simulate,
                                              @Nullable StructureDropHandler loot) {
        var policy = drops ? StructureDamage.DropPolicy.EXISTING_SKILL_RULES : StructureDamage.DropPolicy.NO_DROPS;
        StructurePathDamage.Result result;
        try {
            var request = new StructurePathDamage.Request(start, end, radius, tier, policy, particles, canBlock, simulate,
                    false, false, loot, StructureDamage.Targets.ALL, Optional.empty(), !simulate, true);
            result = StructureDamages.service().path(new StructureDamage.ActiveActor(
                    new StructureOperation.ActorContext(level, breaker)), request);
        } catch (IllegalArgumentException invalidPath) {
            return OptionalDouble.of(0);
        }
        if (result.status() == StructureOperation.Status.BLOCKED && "erosion_tick_budget".equals(result.detail())) {
            return OptionalDouble.empty();
        }
        if (simulate) return OptionalDouble.of(result.distance());
        presentPath(level, start, end, result.removedWorldCells(),
                result.obstruction().flatMap(StructureDamage.Cell::worldPosition).orElse(null));
        return OptionalDouble.of(result.distance());
    }

    private static void presentPath(ServerLevel level, Vec3 start, Vec3 end, List<BlockPos> opened,
                                    @Nullable BlockPos obstruction) {
        if (!opened.isEmpty()) {
            var direction = end.subtract(start).normalize();
            var dimension = level.dimension().identifier();
            for (int from = 0; from < opened.size(); from += BeamMeltPacket.MAX_CELLS) {
                var batch = opened.subList(from, Math.min(opened.size(), from + BeamMeltPacket.MAX_CELLS));
                var packet = new BeamMeltPacket(dimension, BeamMeltPacket.OPENED_CELLS, start, direction, batch);
                for (var observer : level.players()) {
            if (!ServerPlayerUtil.isOnline(observer)) continue;
                if (!ServerPlayerUtil.isOnline(observer)) continue;
                    if (!ServerPlayerUtil.isOnline(observer)) continue;
                    if (batch.stream().anyMatch(cell -> observer.distanceToSqr(Vec3.atCenterOf(cell)) < 64 * 64)) {
                        MisakaNetworkServer.send(observer, packet);
                    }
                }
            }
        }
        if (obstruction != null) {
            var state = level.getBlockState(obstruction);
            var shape = state.getShape(level, obstruction);
            var contact = shape.clip(start, end, obstruction);
            if (contact == null) return;
            var point = contact.getLocation();
            var face = contact.getDirection();
            var packet = new BeamMeltPacket(level.dimension().identifier(), BeamMeltPacket.SURFACE_CONTACT, point,
                    new Vec3(face.getStepX(), face.getStepY(), face.getStepZ()), List.of(obstruction));
            for (var observer : level.players()) {
            if (!ServerPlayerUtil.isOnline(observer)) continue;
                if (!ServerPlayerUtil.isOnline(observer)) continue;
                if (observer.distanceToSqr(point) < 64 * 64) MisakaNetworkServer.send(observer, packet);
            }
        }
    }

    public static void meltHit(ServerLevel level, LivingEntity target, Vec3 start, Vec3 end, float radius) {
        LivingErosion.hit(level, target, start, end, radius);
        hit(level, target, start, end);
    }

    public static boolean contacts(Entity target, Vec3 start, Vec3 end, float radius) {
        return !(target instanceof LivingEntity living)
                || LivingErosion.contacts(living, start, end, radius);
    }

    public static void hit(ServerLevel level, LivingEntity target, Vec3 start, Vec3 end) {
        var delta = end.subtract(start);
        if (delta.lengthSqr() < 1e-9) return;
        var box = target.getBoundingBox();
        var nearest = start.add(delta.scale(Mth.clamp(box.getCenter().subtract(start).dot(delta) / delta.lengthSqr(), 0, 1)));
        var point = box.clip(start, end).orElseGet(() -> new Vec3(Mth.clamp(nearest.x, box.minX, box.maxX),
                Mth.clamp(nearest.y, box.minY, box.maxY), Mth.clamp(nearest.z, box.minZ, box.maxZ)));
        var packet = new BeamMeltPacket(level.dimension().identifier(), target.getId(), point.subtract(target.position()),
                delta.normalize(), List.of());
        for (var observer : level.players()) {
            if (!ServerPlayerUtil.isOnline(observer)) continue;
            if (observer.distanceToSqr(point) < 64 * 64) MisakaNetworkServer.send(observer, packet);
        }
    }
}
