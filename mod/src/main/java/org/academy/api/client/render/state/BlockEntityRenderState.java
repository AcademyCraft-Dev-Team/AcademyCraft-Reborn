package org.academy.api.client.render.state;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

public class BlockEntityRenderState {
    public BlockPos blockPos = BlockPos.ZERO;
    public BlockState blockState = Blocks.AIR.defaultBlockState();
    public int lightCoords;
    public int overlayCoords;
    public @Nullable CrumblingOverlay breakProgress;

    public record CrumblingOverlay(int progress) {}
}
