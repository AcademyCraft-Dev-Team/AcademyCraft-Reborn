package org.academy.internal.client.render.fluid;

import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.neoforge.client.fluid.CustomFluidRenderer;
import org.jspecify.annotations.NonNull;

public final class ImagPhaseFluidRenderer implements CustomFluidRenderer {
    public static final ImagPhaseFluidRenderer INSTANCE = new ImagPhaseFluidRenderer();

    private ImagPhaseFluidRenderer() {
    }

    @Override
    public boolean renderFluid(
            @NonNull FluidRenderer renderer,
            @NonNull FluidState fluidState,
            @NonNull BlockAndTintGetter level,
            @NonNull BlockPos pos,
            FluidRenderer.@NonNull Output output,
            @NonNull BlockState blockState
    ) {
        // Let the normal translucent fluid mesh provide the black liquid body, including
        // vanilla still/flowing texture differences. Stars are real particles in the volume.
        return false;
    }
}
