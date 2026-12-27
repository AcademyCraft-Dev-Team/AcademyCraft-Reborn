package org.academy.internal.client.renderer.blockentity.state;

import org.academy.api.client.render.state.BlockEntityRenderState;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.AnimationState;

public final class SolarGenRenderState extends BlockEntityRenderState {
    public float ageInTicks;
    public Direction facing = Direction.NORTH;
    public AnimationState foldingState = new AnimationState();
    public AnimationState unfoldingState = new AnimationState();
}
