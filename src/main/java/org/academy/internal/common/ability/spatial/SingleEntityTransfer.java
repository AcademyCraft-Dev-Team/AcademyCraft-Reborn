package org.academy.internal.common.ability.spatial;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import org.academy.AcademyCraft;
import org.academy.api.server.ability.spatial.EntitySpatialTransfers;
import org.academy.api.server.team.TeamRelations;
import org.academy.internal.common.ability.teleport.chunk.TeleportChunkForceManager;
import org.academy.internal.common.ability.teleport.targeting.TeleportSync;
import org.academy.internal.common.ability.teleport.targeting.TeleportEntityLookup;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.common.world.damagesource.FriendlyFireSetting;
import org.academy.mixin.common.EntityStateAccessor;

import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;

import static org.academy.api.server.ability.spatial.EntitySpatialTransfers.Status;

/** Deliberately bounded prototype adapter; no world scan, block edits or entity serialization to a new live copy. */
public final class SingleEntityTransfer {
    private static final int MAX_DESTINATION_CHUNKS = 4;
    private SingleEntityTransfer() {}

    public static EntitySpatialTransfers.Result transfer(LivingEntity caster,
            EntitySpatialTransfers.Target selection, EntitySpatialTransfers.Address destination,
            Predicate<Entity> admittedTarget) {
        Objects.requireNonNull(caster, "caster");
        Objects.requireNonNull(selection, "selection");
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(admittedTarget, "admittedTarget");
        if (!(caster.level() instanceof ServerLevel casterLevel)) return result(Status.INVALID_CASTER, null);
        var server = casterLevel.getServer();
        if (!server.isSameThread()) throw new IllegalStateException("Entity transfer requires the server thread");
        if (!caster.isAlive() || caster.isRemoved() || caster.isSpectator()) return result(Status.INVALID_CASTER, null);
        var source = server.getLevel(selection.expectedSource().dimension());
        var targetLevel = server.getLevel(destination.dimension());
        if (source == null || targetLevel == null) return result(Status.UNKNOWN_DIMENSION, null);
        var entity = TeleportEntityLookup.near(source, selection.uuid(), selection.expectedSource().position());
        if (entity == null || entity.isRemoved() || !entity.isAlive()
                || entity.position().distanceToSqr(selection.expectedSource().position()) > 1.0) {
            return result(Status.TARGET_STALE, null);
        }
        if (!supported(entity)) return result(Status.UNSUPPORTED, entity);
        if (caster == entity || !admittedTarget.test(entity)
                || TeamRelations.areAllied(caster, entity) || TeamRelations.areAllied(entity, caster)
                || caster instanceof ServerPlayer player && FriendlyFireSetting.shouldPrevent(player, (LivingEntity) entity)
                || !EntityMotionGuard.canApplyMotionFrom(caster, entity)
                || EntityMotionGuard.callWithMotionSource(caster, () -> EntityMotionGuard.shouldBlockTeleport(entity))) {
            return result(Status.DENIED, entity);
        }
        var bounds = entity.getBoundingBox().move(destination.position().subtract(entity.position()));
        if (bounds.minY < targetLevel.getMinY() || bounds.maxY > targetLevel.getMaxY()
                || !targetLevel.getWorldBorder().isWithinBounds(bounds)) return result(Status.BLOCKED, entity);
        if (!permitted(caster, source, entity.getBoundingBox()) || !permitted(caster, targetLevel, bounds)) {
            return result(Status.DENIED, entity);
        }
        var min = BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ);
        var max = BlockPos.containing(Math.nextDown(bounds.maxX), Math.nextDown(bounds.maxY), Math.nextDown(bounds.maxZ));
        long chunks = (long) ((max.getX() >> 4) - (min.getX() >> 4) + 1)
                * ((max.getZ() >> 4) - (min.getZ() >> 4) + 1);
        if (chunks < 1 || chunks > MAX_DESTINATION_CHUNKS) return result(Status.BUDGET_EXCEEDED, entity);
        var operation = "single_entity_transfer_" + UUID.randomUUID();
        try {
            TeleportChunkForceManager.forceRegion(targetLevel, operation,
                    min.getX(), min.getZ(), max.getX(), max.getZ(), 40);
            for (int x = min.getX() >> 4; x <= max.getX() >> 4; x++) {
                for (int z = min.getZ() >> 4; z <= max.getZ() >> 4; z++) targetLevel.getChunk(x, z);
            }
            if (!targetLevel.noCollision(entity, bounds)) return result(Status.BLOCKED, entity);
            if (targetLevel != source && TeleportEntityLookup.owns(targetLevel, entity.getUUID())) {
                return result(Status.REJECTED, entity);
            }
            // Chunk loading and external permission callbacks may have changed the original target.
            if (TeleportEntityLookup.near(source, selection.uuid(), selection.expectedSource().position()) != entity
                    || entity.isRemoved() || !entity.isAlive()
                    || entity.position().distanceToSqr(selection.expectedSource().position()) > 1.0) {
                return result(Status.TARGET_STALE, null);
            }
            if (!caster.isAlive() || caster.isRemoved() || caster.level() != casterLevel) {
                return result(Status.INVALID_CASTER, entity);
            }
            if (!supported(entity)) return result(Status.UNSUPPORTED, entity);
            if (EntityMotionGuard.callWithMotionSource(caster, () -> EntityMotionGuard.shouldBlockTeleport(entity))) {
                return result(Status.DENIED, entity);
            }
            var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, source.registryAccess());
            entity.saveWithoutId(output);
            var snapshot = output.buildResult();
            Entity arrived = null;
            try {
                arrived = EntityMotionGuard.callWithMotionSource(caster, () ->
                        TeleportSync.teleportInstantlyAndResolve(entity, targetLevel, destination.position()));
            } catch (RuntimeException failure) {
                AcademyCraft.LOGGER.warn("Single entity transfer callback failed for {}", entity.getUUID(), failure);
                // A completion listener may throw after vanilla already admitted the unique destination.
                var candidate = TeleportEntityLookup.near(targetLevel, entity.getUUID(), destination.position());
                if (candidate != null && !candidate.isRemoved() && candidate.level() == targetLevel
                        && candidate.position().distanceToSqr(destination.position()) < 1.0e-8
                        && (source == targetLevel || !TeleportEntityLookup.owns(source, entity.getUUID()))) arrived = candidate;
            }
            if (arrived != null && arrived.position().distanceToSqr(destination.position()) < 1.0e-8
                    && (source == targetLevel || !TeleportEntityLookup.owns(source, entity.getUUID()))) {
                arrived.resetFallDistance();
                return result(Status.TRANSFERRED, arrived);
            }
            return restore(source, targetLevel, entity, snapshot);
        } finally {
            TeleportChunkForceManager.release(operation);
        }
    }

    private static boolean supported(Entity entity) {
        return entity instanceof Mob mob && !entity.isPassenger() && !entity.isVehicle() && !mob.isLeashed()
                && entity.getClass().getName().startsWith("net.minecraft.")
                && BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getNamespace().equals("minecraft")
                && entity.getType() != EntityTypes.ENDER_DRAGON && entity.getType() != EntityTypes.WITHER;
    }

    private static boolean permitted(LivingEntity caster, ServerLevel level, AABB bounds) {
        var min = BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ);
        var max = BlockPos.containing(Math.nextDown(bounds.maxX), Math.nextDown(bounds.maxY), Math.nextDown(bounds.maxZ));
        long cells = (long) (max.getX() - min.getX() + 1) * (max.getY() - min.getY() + 1)
                * (max.getZ() - min.getZ() + 1);
        if (cells <= 0 || cells > 512) return false;
        for (var position : BlockPos.betweenClosed(min, max)) {
            if (!caster.mayInteract(level, position) || !level.mayInteract(caster, position)) return false;
        }
        return true;
    }

    private static EntitySpatialTransfers.Result restore(ServerLevel source, ServerLevel destination,
                                                         Entity original, CompoundTag snapshot) {
        var id = original.getUUID();
        if (source != destination && TeleportEntityLookup.owns(destination, id)
                || TeleportEntityLookup.owns(source, id)
                && TeleportEntityLookup.near(source, id, original.position()) != original
                || original.level() != source) return result(Status.RECOVERY_REQUIRED, original);
        try {
            EntityMotionGuard.runInternalCorrection(original, () -> {
                original.load(TagValueInput.create(ProblemReporter.DISCARDING, source.registryAccess(), snapshot));
                if (original.getRemovalReason() == Entity.RemovalReason.CHANGED_DIMENSION) {
                    ((EntityStateAccessor) original).academy$setRemovalReason(null);
                }
            });
            if (original.isRemoved()) return result(Status.RECOVERY_REQUIRED, original);
            if (!TeleportEntityLookup.owns(source, id) && !source.addFreshEntity(original)) {
                return result(Status.RECOVERY_REQUIRED, original);
            }
            if (TeleportEntityLookup.near(source, id, original.position()) != original) {
                return result(Status.RECOVERY_REQUIRED, original);
            }
            return result(Status.REJECTED, original);
        } catch (RuntimeException failure) {
            AcademyCraft.LOGGER.error("Single entity transfer requires recovery for {}", id, failure);
            return result(Status.RECOVERY_REQUIRED, original);
        }
    }

    private static EntitySpatialTransfers.Result result(Status status, Entity entity) {
        return new EntitySpatialTransfers.Result(status, entity);
    }
}
