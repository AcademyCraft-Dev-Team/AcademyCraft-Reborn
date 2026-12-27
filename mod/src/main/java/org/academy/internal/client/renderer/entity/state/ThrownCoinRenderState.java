package org.academy.internal.client.renderer.entity.state;

import net.minecraft.world.item.ItemStack;
import org.academy.api.client.render.state.EntityRenderState;

public class ThrownCoinRenderState extends EntityRenderState {
    public float angle;
    public ItemStack item = ItemStack.EMPTY;
}
