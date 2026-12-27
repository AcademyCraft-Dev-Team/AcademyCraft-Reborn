package org.academy.addon.client.renderer.entity.state;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import org.academy.addon.common.world.entity.ability.DarkmatterBeetle;

public final class DarkmatterCreatureRenderState {
    public int headModel;
    public int torsoModel;
    public int limbsModel;
    public int additionalModel;
    public boolean gammaCatalyzed;
    public boolean swimming;
    public float aimYaw;
    public float aimPitch;
    public float attackProgress;
    public int animationPhaseSeed;
    public double distanceToCameraSq;
    public float ageInTicks;
    public float walkAnimationPos;
    public float walkAnimationSpeed;

    public void update(DarkmatterBeetle entity, float attackProgress, float walkPosition, float walkSpeed, float age) {
        headModel = entity.headModel();
        torsoModel = entity.torsoModel();
        limbsModel = entity.limbsModel();
        additionalModel = entity.additionalModel();
        gammaCatalyzed = entity.gammaCatalyzed();
        swimming = entity.isInWater();
        aimYaw = Mth.wrapDegrees(entity.getYHeadRot() - entity.yBodyRot);
        aimPitch = entity.getXRot();
        this.attackProgress = attackProgress;
        animationPhaseSeed = entity.getId();
        distanceToCameraSq = Minecraft.getInstance().getEntityRenderDispatcher().distanceToSqr(entity);
        ageInTicks = age;
        walkAnimationPos = walkPosition;
        walkAnimationSpeed = walkSpeed;
    }
}
