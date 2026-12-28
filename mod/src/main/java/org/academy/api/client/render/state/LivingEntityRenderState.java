package org.academy.api.client.render.state;

import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.jspecify.annotations.Nullable;

public class LivingEntityRenderState extends EntityRenderState {
    public float bodyRot;
    public float walkAnimationPos;
    public float walkAnimationSpeed;
    public float wornHeadAnimationPos;
    public float deathTime;
    public float ticksSinceKineticHitFeedback;
    public boolean hasRedOverlay;
    public boolean isUpsideDown;
    public boolean isAutoSpinAttack;
    public boolean isBaby;
    public boolean isInvisibleToPlayer;
    public float scale = 1;
    public float ageScale = 1;
    public @Nullable Direction bedOrientation;

    @Override
    public void extract(Entity entity, float tick) {
        super.extract(entity, tick);
        if (!(entity instanceof LivingEntity living)) return;
        bodyRot = Mth.rotLerp(tick, living.yBodyRotO, living.yBodyRot);
        yRot = Mth.wrapDegrees(Mth.rotLerp(tick, living.yHeadRotO, living.yHeadRot) - bodyRot);
        walkAnimationPos = living.walkAnimation.position(tick);
        walkAnimationSpeed = living.walkAnimation.speed(tick);
        wornHeadAnimationPos = walkAnimationPos;
        isBaby = living.isBaby();
        isAutoSpinAttack = living.isAutoSpinAttack();
        scale = living.getScale();
        ageScale = living.getAgeScale();
        bedOrientation = living.getBedOrientation();
        deathTime = living.deathTime > 0 ? living.deathTime + tick : 0;
        hasRedOverlay = living.hurtTime > 0 || deathTime > 0;
        isUpsideDown = LivingEntityRenderer.isEntityUpsideDown(living);
        if (isUpsideDown) {
            xRot = -xRot;
            yRot = -yRot;
        }
    }
}
