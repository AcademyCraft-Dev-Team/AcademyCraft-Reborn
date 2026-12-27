package org.academy.api.client.render.state;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import org.jspecify.annotations.Nullable;

public class ArmedEntityRenderState extends LivingEntityRenderState {
    public HumanoidArm mainArm = HumanoidArm.RIGHT;
    public HumanoidModel.ArmPose leftArmPose = HumanoidModel.ArmPose.EMPTY;
    public HumanoidModel.ArmPose rightArmPose = HumanoidModel.ArmPose.EMPTY;
    public float swingAnimation;
    public @Nullable SwingDescription currentSwing;

    public record SwingDescription(InteractionHand hand) {
        public HumanoidArm asArm(HumanoidArm mainArm) {
            return hand == InteractionHand.MAIN_HAND ? mainArm : mainArm.getOpposite();
        }
    }

    @Override
    public void extract(Entity entity, float tick) {
        super.extract(entity, tick);
        if (!(entity instanceof LivingEntity living)) return;
        mainArm = living.getMainArm();
        swingAnimation = living.getAttackAnim(tick);
        currentSwing = living.swinging ? new SwingDescription(living.swingingArm) : null;
        var leftHandItemStack = mainArm == HumanoidArm.LEFT ? living.getMainHandItem() : living.getOffhandItem();
        var rightHandItemStack = mainArm == HumanoidArm.RIGHT ? living.getMainHandItem() : living.getOffhandItem();
        leftArmPose = leftHandItemStack.isEmpty() ? HumanoidModel.ArmPose.EMPTY : HumanoidModel.ArmPose.ITEM;
        rightArmPose = rightHandItemStack.isEmpty() ? HumanoidModel.ArmPose.EMPTY : HumanoidModel.ArmPose.ITEM;
    }
}
