package org.academy.internal.common.ability.accelerator.flight;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.WingPose;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.jspecify.annotations.Nullable;

/**
 * Synchronizes wing-flight animation state. Fast flight reuses the vanilla compact
 * fall-flying pose dimensions without enabling vanilla fall-flying movement state.
 */
public final class WingFlightPose {
    public static final long BOOST_GRACE_TICKS = 5L;
    public static final double COASTING_MIN_HORIZONTAL_SPEED_SQR = 1.0E-4;
    public static final double COASTING_MIN_VERTICAL_SPEED = 0.1;

    private WingFlightPose() {
    }

    public static boolean isBoosting(long now, @Nullable Long lastBoostTick) {
        return lastBoostTick != null
                && now >= lastBoostTick
                && now - lastBoostTick <= BOOST_GRACE_TICKS;
    }

    public static boolean isCoasting(@Nullable Vec3 movement) {
        if (movement == null) return false;
        var horizontalSpeedSqr = movement.x * movement.x + movement.z * movement.z;
        var verticalSpeed = Math.abs(movement.y);
        return Double.isFinite(horizontalSpeedSqr)
                && Double.isFinite(verticalSpeed)
                && (horizontalSpeedSqr >= COASTING_MIN_HORIZONTAL_SPEED_SQR
                || verticalSpeed >= COASTING_MIN_VERTICAL_SPEED);
    }

    public static WingPose coastingPose(Player avatar) {
        return isCoasting(avatar.getDeltaMovement()) ? WingPose.SLOW : WingPose.IDLE;
    }

    public static boolean usesCompactCollision(Player avatar) {
        return hasActiveWing(avatar)
                && avatar.getExistingData(AttachmentTypes.WING_FLIGHT_POSE.get()).orElse(WingPose.IDLE) == WingPose.FAST;
    }

    public static boolean hasActiveFlightPose(Player avatar) {
        return hasActiveWing(avatar)
                && avatar.getExistingData(AttachmentTypes.WING_FLIGHT_POSE.get()).orElse(WingPose.IDLE) != WingPose.IDLE;
    }

    public static boolean hasActiveWing(Player avatar) {
        return Boolean.TRUE.equals(avatar.getExistingDataOrNull(AttachmentTypes.ACTIVATED_STORM_WING.get()))
                || Boolean.TRUE.equals(avatar.getExistingDataOrNull(AttachmentTypes.ACTIVATED_BLACK_WING.get()))
                || Boolean.TRUE.equals(avatar.getExistingDataOrNull(AttachmentTypes.ACTIVATED_WHITE_WING.get()))
                || Boolean.TRUE.equals(avatar.getExistingDataOrNull(AttachmentTypes.ACTIVATED_PLATINUM_WING.get()));
    }

    public static void sync(ServerPlayer player, WingPose pose) {
        var type = AttachmentTypes.WING_FLIGHT_POSE.get();
        if (player.getData(type) == pose) return;
        player.setData(type, pose);
        player.syncData(type);
    }
}
