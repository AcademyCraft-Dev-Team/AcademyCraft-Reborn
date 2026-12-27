package org.academy.api.client.render.state;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

public class HumanoidRenderState extends ArmedEntityRenderState {
    public boolean isCrouching;
    public boolean isFallFlying;
    public boolean isVisuallySwimming;
    public boolean isUsingItem;
    public boolean isPassenger;
    public float swimAmount;
    public InteractionHand useItemHand = InteractionHand.MAIN_HAND;
    public float ticksUsingItem;

    @Override
    public void extract(Entity entity, float tick) {
        super.extract(entity, tick);
        if (!(entity instanceof LivingEntity living)) return;
        isCrouching = living.isCrouching();
        isFallFlying = living.isFallFlying();
        isVisuallySwimming = living.isVisuallySwimming();
        isUsingItem = living.isUsingItem();
        useItemHand = living.getUsedItemHand();
        swimAmount = living.getSwimAmount(tick);
        ticksUsingItem = living.getTicksUsingItem();
        isPassenger = living.isPassenger();
    }
}
