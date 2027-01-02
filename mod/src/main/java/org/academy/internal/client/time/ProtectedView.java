package org.academy.internal.client.time;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.vehicle.minecart.Minecart;
import net.minecraft.world.entity.vehicle.minecart.NewMinecartBehavior;
import net.minecraft.world.phys.Vec3;

public final class ProtectedView {
    private ProtectedView() {
    }

    public static Vec3 eye(Entity entity, float phase, float height) {
        if (entity.getVehicle() instanceof Minecart cart && cart.getBehavior() instanceof NewMinecartBehavior behavior
                && behavior.cartHasPosRotLerp()) {
            var offset = cart.getPassengerRidingPosition(entity).subtract(cart.position())
                    .subtract(entity.getVehicleAttachmentPoint(cart)).add(0, height, 0);
            return behavior.getCartLerpPosition(phase).add(offset);
        }
        return new Vec3(Mth.lerp(phase, entity.xo, entity.getX()),
                Mth.lerp(phase, entity.yo, entity.getY()) + height,
                Mth.lerp(phase, entity.zo, entity.getZ()));
    }

    public static float distance(Entity entity) {
        float distance = entity instanceof LivingEntity living ? distanceFor(living) : 4.0F;
        return entity.getVehicle() instanceof LivingEntity mount ? Math.max(distance, distanceFor(mount)) : distance;
    }

    private static float distanceFor(LivingEntity entity) {
        return (float) entity.getAttributeValue(Attributes.CAMERA_DISTANCE) * entity.getScale();
    }

    public static float playerFrame(LocalPlayer player) {
        var mc = Minecraft.getInstance();
        return player.level().tickRateManager().isEntityFrozen(player)
                ? 1.0F : mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
    }

    public static void restore(LocalPlayer player, LivingEntityRenderState state, float phase) {
        state.partialTick = phase;
        state.x = Mth.lerp(phase, player.xOld, player.getX());
        state.y = Mth.lerp(phase, player.yOld, player.getY());
        state.z = Mth.lerp(phase, player.zOld, player.getZ());
        float head = Mth.rotLerp(phase, player.yHeadRotO, player.yHeadRot);
        float body = player.getVehicle() instanceof LivingEntity mount
                ? ridingYaw(head, Mth.rotLerp(phase, mount.yBodyRotO, mount.yBodyRot))
                : Mth.rotLerp(phase, player.yBodyRotO, player.yBodyRot);
        float sign = state.isUpsideDown ? -1.0F : 1.0F;
        state.bodyRot = body;
        state.yRot = sign * Mth.wrapDegrees(head - body);
        state.xRot = sign * player.getXRot(phase);
    }

    static float ridingYaw(float head, float mount) {
        float difference = Math.clamp(Mth.wrapDegrees(head - mount), -85.0F, 85.0F);
        float body = head - difference;
        if (Math.abs(difference) > 50.0F) body += difference * 0.2F;
        return body;
    }
}
