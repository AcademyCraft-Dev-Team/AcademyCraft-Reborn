package org.academy.internal.client.renderer.entity.state;

import org.academy.api.client.render.state.EntityRenderState;
import net.minecraft.world.item.ItemStack;

public final class MagneticWeaponBladeRenderState extends EntityRenderState {
    public ItemStack weapon = ItemStack.EMPTY;
    public boolean attacking;
    public float roll;
}
