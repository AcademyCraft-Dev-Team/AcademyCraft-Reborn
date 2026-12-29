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
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.server.ability.program.PrecisionTarget;
import org.academy.api.server.ability.spatial.EntitySpatialTransfers;
import org.academy.api.server.team.TeamRelations;
import org.academy.api.server.entity.EntityVitalTransfers;
import org.academy.internal.common.ability.teleport.chunk.ChunkTicketLeaseManager;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapRegion;
import org.academy.internal.common.ability.teleport.targeting.TeleportSync;
import org.academy.internal.common.ability.teleport.targeting.TeleportEntityLookup;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.common.structure.StructureBackendRouter;
import org.academy.internal.common.world.damagesource.FriendlyFireSetting;
import org.academy.mixin.common.EntityStateAccessor;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.UUID;

import static org.academy.api.server.ability.spatial.EntitySpatialTransfers.Status;

/** Bounded transfer with verified unique ownership and rollback on failed destination admission. */
public final class SingleEntityTransfer {
    private static final int MAX_DESTINATION_CHUNKS = 4;
    private SingleEntityTransfer() {}

    public static EntitySpatialTransfers.Result transfer(LivingEntity caster,
            EntitySpatialTransfers.Target selection, EntitySpatialTransfers.Address destination,
            EntitySpatialTransfers.Admission admission) {
        return transfer(caster, selection, destination, admission, false);
    }

    /** Read-only admission for an already resident same-level movement. Never settles defenses. */
    public static @Nullable Status residentRejection(LivingEntity caster, LivingEntity target, AABB destination,
                                                     EntitySpatialTransfers.Admission admission) {
        var binding = PrecisionTarget.current(caster);
        if (!(target.level() instanceof ServerLevel level) || caster.level() != level
                && (binding == null || binding.entity() != target || !binding.valid())
                || unsupported(target, admission)) return Status.UNSUPPORTED;
        if (disallowed(caster, target, admission) || EntityMotionGuard.wouldBlockTeleportFrom(caster, target)) {
            return Status.DENIED;
        }
        return boundsRejection(caster, target, level, level, destination);
    }

    /** Same transfer and recovery guarantees without creating a chunk lease or requesting a chunk. */
    public static EntitySpatialTransfers.Result transferResident(LivingEntity caster, LivingEntity target,
            Vec3 destination, EntitySpatialTransfers.Admission admission) {
        var binding = PrecisionTarget.current(caster);
        if (target.level() != caster.level() && (binding == null || binding.entity() != target || !binding.valid()))
            return result(Status.DENIED, null);
        var dimension = target.level().dimension();
        var start = new EntitySpatialTransfers.Address(dimension, target.position());
        var end = new EntitySpatialTransfers.Address(dimension, destination);
        return transfer(caster, new EntitySpatialTransfers.Target(target.getUUID(), start), end, admission, true);
    }

    static EntitySpatialTransfers.Result transfer(LivingEntity caster,
            EntitySpatialTransfers.Target selection, EntitySpatialTransfers.Address destination,
            EntitySpatialTransfers.Admission admission, boolean resident) {
        Objects.requireNonNull(caster, "caster");
        Objects.requireNonNull(selection, "selection");
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(admission, "admission");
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
        if (unsupported(entity, admission)) return result(Status.UNSUPPORTED, entity);
        try (var _ = EntityMotionGuard.cooperativeMotion(caster, entity, admission.cooperative())) {
            if (disallowed(caster, entity, admission)
                    || !EntityMotionGuard.canApplyMotionFrom(caster, entity)
                    || EntityMotionGuard.testWithMotionSource(caster, () -> EntityMotionGuard.shouldBlockTeleport(entity))) {
                return result(Status.DENIED, entity);
            }
            var bounds = entity.getBoundingBox().move(destination.position().subtract(entity.position()));
            var rejection = boundsRejection(caster, entity, source, targetLevel, bounds);
            if (rejection != null) return result(rejection, entity);
            var min = BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ);
            var max = BlockPos.containing(Math.nextDown(bounds.maxX), Math.nextDown(bounds.maxY), Math.nextDown(bounds.maxZ));
            var operation = resident ? null : "single_entity_transfer_" + UUID.randomUUID();
            try {
                if (!resident) {
                    ChunkTicketLeaseManager.acquireSpatial(targetLevel, operation, new ChunkLeapRegion(targetLevel.dimension(),
                            min.getX() >> 4, min.getZ() >> 4, (max.getX() >> 4) - (min.getX() >> 4) + 1,
                            (max.getZ() >> 4) - (min.getZ() >> 4) + 1));
                }
                for (int x = min.getX() >> 4; x <= max.getX() >> 4; x++) {
                    for (int z = min.getZ() >> 4; z <= max.getZ() >> 4; z++) {
                        if (!resident) targetLevel.getChunk(x, z);
                        else if (targetLevel.getChunkSource().getChunkNow(x, z) == null) return result(Status.BLOCKED, entity);
                    }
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
                if (unsupported(entity, admission)) return result(Status.UNSUPPORTED, entity);
                if (!admission.targets().test(entity)) return result(Status.DENIED, entity);
                if (EntityMotionGuard.testWithMotionSource(caster, () -> EntityMotionGuard.shouldBlockTeleport(entity))) {
                    return result(Status.DENIED, entity);
                }
                var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, source.registryAccess());
                entity.saveWithoutId(output);
                var snapshot = output.buildResult();
                try (var _ = EntityVitalTransfers.begin((LivingEntity) entity, targetLevel)) {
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
                    if (entity instanceof ServerPlayer) {
                        return result(entity.level() == source && source.getEntity(entity.getUUID()) == entity
                                ? Status.REJECTED : Status.RECOVERY_REQUIRED, entity);
                    }
                    return restore(source, targetLevel, entity, snapshot);
                }
            } finally {
                if (operation != null) ChunkTicketLeaseManager.release(operation);
            }
        }
    }

    private static boolean disallowed(LivingEntity caster, Entity entity, EntitySpatialTransfers.Admission admission) {
        return (caster == entity && !admission.self()) || !admission.targets().test(entity)
                || (!admission.allies() && (TeamRelations.areAllied(caster, entity) || TeamRelations.areAllied(entity, caster)
                || (caster instanceof ServerPlayer player && FriendlyFireSetting.shouldPrevent(player, (LivingEntity) entity))));
    }

    private static @Nullable Status boundsRejection(LivingEntity caster, Entity entity, ServerLevel source,
                                                    ServerLevel destination, AABB bounds) {
        if (bounds.minY < destination.getMinY() || bounds.maxY > destination.getMaxY()
                || !destination.getWorldBorder().isWithinBounds(bounds)) return Status.BLOCKED;
        if (isInteractionDenied(caster, source, entity.getBoundingBox()) || isInteractionDenied(caster, destination, bounds)) {
            return Status.DENIED;
        }
        var min = BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ);
        var max = BlockPos.containing(Math.nextDown(bounds.maxX), Math.nextDown(bounds.maxY), Math.nextDown(bounds.maxZ));
        long chunks = (long) ((max.getX() >> 4) - (min.getX() >> 4) + 1)
                * ((max.getZ() >> 4) - (min.getZ() >> 4) + 1);
        return chunks < 1 || chunks > MAX_DESTINATION_CHUNKS ? Status.BUDGET_EXCEEDED : null;
    }

    private static boolean unsupported(Entity entity, EntitySpatialTransfers.Admission admission) {
        return !(entity instanceof LivingEntity) || (!(entity instanceof Mob) && (!admission.players() || !(entity instanceof ServerPlayer)))
                || entity.isPassenger() || entity.isVehicle() || ((entity instanceof Mob mob) && mob.isLeashed())
                || (!admission.modEntities() && (!entity.getClass().getName().startsWith("net.minecraft.")
                || !BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getNamespace().equals("minecraft")))
                || entity.getType() == EntityTypes.ENDER_DRAGON || entity.getType() == EntityTypes.WITHER;
    }

    private static boolean isInteractionDenied(LivingEntity caster, ServerLevel level, AABB bounds) {
        var min = BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ);
        var max = BlockPos.containing(Math.nextDown(bounds.maxX), Math.nextDown(bounds.maxY), Math.nextDown(bounds.maxZ));
        long cells = (long) (max.getX() - min.getX() + 1) * (max.getY() - min.getY() + 1)
                * (max.getZ() - min.getZ() + 1);
        if (cells <= 0 || cells > 512) return true;
        for (var position : BlockPos.betweenClosed(min, max)) {
            if (StructureBackendRouter.privateBlockPosition(level, position)
                    || !caster.mayInteract(level, position) || !level.mayInteract(caster, position)) return true;
        }
        return false;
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
