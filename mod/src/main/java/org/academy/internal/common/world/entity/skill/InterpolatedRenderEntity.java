package org.academy.internal.common.world.entity.skill;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import org.academy.api.common.world.entity.RenderOnlyEntity;

abstract class InterpolatedRenderEntity extends RenderOnlyEntity {
    private int interpolationSteps;
    private double targetX;
    private double targetY;
    private double targetZ;
    private float targetYaw;
    private float targetPitch;

    protected InterpolatedRenderEntity(EntityType<?> type, Level level) {
        super(type, level);
    }

    @Override
    public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
        if (steps <= 0) {
            interpolationSteps = 0;
            super.lerpTo(x, y, z, yaw, pitch, steps);
            return;
        }
        targetX = x;
        targetY = y;
        targetZ = z;
        targetYaw = yaw;
        targetPitch = pitch;
        interpolationSteps = steps;
    }

    @Override
    public void tick() {
        super.tick();
        if (interpolationSteps > 0) {
            lerpPositionAndRotationStep(interpolationSteps, targetX, targetY, targetZ, targetYaw, targetPitch);
            interpolationSteps--;
        }
    }
}
