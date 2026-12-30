package org.academy.internal.common.ability.teleport.targeting;

import org.academy.api.server.util.ServerPlayerUtil;
import org.academy.internal.common.ability.teleport.effect.TeleportCompletedEvent;
import org.academy.internal.common.ability.teleport.network.InstantTeleportSyncPacket;


import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkServer;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Forces ability-driven teleports to use an absolute entity-position update.
 */
public final class TeleportSync {
    private static final double CLIENT_SNAP_RANGE_SQUARED = 256.0 * 256.0;
    static final Set<Relative> PRESERVED_VIEW_ROTATION =
            Set.of(Relative.Y_ROT, Relative.X_ROT);
    private static final Set<Entity> PENDING_ABSOLUTE_SYNCS =
            Collections.newSetFromMap(new WeakHashMap<>());

    private TeleportSync() {
    }

    public static boolean teleportInstantly(@Nullable Entity entity, @Nullable Vec3 destination) {
        if (entity == null || destination == null
                || !(entity.level() instanceof ServerLevel)
                || EntityMotionGuard.shouldBlockTeleport(entity)) {
            return false;
        }
        return teleportInstantly(entity, (ServerLevel) entity.level(), destination);
    }

    public static boolean teleportInstantly(
            Entity entity,
            ServerLevel destinationLevel,
            Vec3 destination
    ) {
        return teleportInstantlyAndResolve(entity, destinationLevel, destination) != null;
    }

    /** Teleports with an explicit, absolute view direction, including the owning client. */
    public static boolean teleportInstantly(
            Entity entity, ServerLevel destinationLevel, Vec3 destination, float yaw, float pitch
    ) {
        return teleportInstantlyAndResolve(entity, destinationLevel, destination, yaw, pitch) != null;
    }

    public static @Nullable Entity teleportInstantlyAndResolve(
            Entity entity, ServerLevel destinationLevel, Vec3 destination, float yaw, float pitch
    ) {
        return teleportResolved(entity, destinationLevel, destination, yaw, pitch, false);
    }

    /** Returns the admitted destination instance; cross-dimension travel can replace the source. */
    public static @Nullable Entity teleportInstantlyAndResolve(
            Entity entity, ServerLevel destinationLevel, Vec3 destination
    ) {
        return teleportResolved(entity, destinationLevel, destination, 0.0f, 0.0f, true);
    }

    private static @Nullable Entity teleportResolved(
            @Nullable Entity entity, @Nullable ServerLevel destinationLevel, @Nullable Vec3 destination,
            float yaw, float pitch, boolean preserveViewRotation
    ) {
        if (entity == null || destinationLevel == null || destination == null
                || TeleportEntityLookup.sectionWindow(destination) == null
                || !Float.isFinite(yaw) || !Float.isFinite(pitch)
                || !(entity.level() instanceof ServerLevel)
                || EntityMotionGuard.shouldBlockTeleport(entity, destination)) {
            return null;
        }
        var sourceLevel = (ServerLevel) entity.level();
        var origin = entity.getBoundingBox().getCenter();
        var preTeleportYaw = entity.getYRot();
        var preTeleportPitch = entity.getXRot();
        synchronized (PENDING_ABSOLUTE_SYNCS) {
            PENDING_ABSOLUTE_SYNCS.add(entity);
        }
        final boolean accepted;
        try {
            accepted = entity.teleportTo(
                    destinationLevel,
                    destination.x,
                    destination.y,
                    destination.z,
                    preserveViewRotation ? PRESERVED_VIEW_ROTATION : Set.of(),
                    yaw,
                    pitch,
                    false
            );
        } catch (RuntimeException failure) {
            synchronized (PENDING_ABSOLUTE_SYNCS) {
                PENDING_ABSOLUTE_SYNCS.remove(entity);
            }
            throw failure;
        }
        var arrived = accepted ? TeleportEntityLookup.near(destinationLevel, entity.getUUID(), destination) : null;
        synchronized (PENDING_ABSOLUTE_SYNCS) {
            PENDING_ABSOLUTE_SYNCS.remove(entity);
            if (arrived != null && !arrived.isRemoved() && arrived.level() == destinationLevel
                    && arrived.position().distanceToSqr(destination) < 1.0e-8) {
                PENDING_ABSOLUTE_SYNCS.add(arrived);
            }
        }
        if (arrived == null || arrived.isRemoved() || arrived.level() != destinationLevel
                || arrived.position().distanceToSqr(destination) >= 1.0e-8) {
            return null;
        }
        if (!preserveViewRotation && arrived instanceof LivingEntity living) {
            living.setYHeadRot(yaw);
        }
        arrived.needsSync = true;
        var packet = new InstantTeleportSyncPacket(
                arrived.getId(), arrived.position(), arrived.getYRot(), arrived.getXRot(),
                preserveViewRotation);
        for (var observer : destinationLevel.players()) {
            if (!ServerPlayerUtil.isOnline(observer)) continue;
            if (observer == arrived
                    || observer.position().distanceToSqr(destination) <= CLIENT_SNAP_RANGE_SQUARED) {
                MisakaNetworkServer.send(observer, packet);
            }
        }
        NeoForge.EVENT_BUS.post(new TeleportCompletedEvent(
                arrived,
                sourceLevel,
                destinationLevel,
                origin,
                arrived.getBoundingBox().getCenter(),
                preTeleportYaw,
                preTeleportPitch
        ));
        return arrived;
    }

    public static boolean consumeAbsoluteSync(Entity entity) {
        synchronized (PENDING_ABSOLUTE_SYNCS) {
            return PENDING_ABSOLUTE_SYNCS.remove(entity);
        }
    }
}
