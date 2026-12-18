package org.academy.internal.common.world.level.block.entity;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

final class GeneratorOutput {
    static final int SOLAR_PER_TICK = 512;
    static final int WIND_PER_TICK = 4_096;

    private GeneratorOutput() {
    }

    static int solar(int brightness) {
        return brightness > 0 ? SOLAR_PER_TICK : 0;
    }

    static int geothermal(BlockState heatSource) {
        if (heatSource.is(Blocks.MAGMA_BLOCK)) return 128;
        return heatSource.is(Blocks.LAVA) && heatSource.getFluidState().isSource() ? 256 : 0;
    }
}
