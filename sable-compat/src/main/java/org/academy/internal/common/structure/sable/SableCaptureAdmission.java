package org.academy.internal.common.structure.sable;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.academy.internal.common.structure.transaction.NativeCaptureWhitelist;
import org.jspecify.annotations.Nullable;

import java.util.Set;

final class SableCaptureAdmission {
    private SableCaptureAdmission() {}

    private static final class Terrain {

        private static final Set<Block> BLOCKS = Set.of(Blocks.SHORT_GRASS, Blocks.FERN, Blocks.DEAD_BUSH,
                Blocks.WHEAT, Blocks.CARROTS, Blocks.POTATOES, Blocks.BEETROOTS,
                Blocks.FARMLAND, Blocks.DIRT_PATH);
    }

    static @Nullable String rejectionDetail(ServerLevel host, BlockPos position, BlockState state,
                                             @Nullable BlockEntity blockEntity) {
        if (org.academy.internal.common.structure.transaction.StructureCellPayload.container(state)
                || state.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED)) {
            return org.academy.internal.common.structure.transaction.StructureCellPayload.rejection(host, position, state, blockEntity);
        }
        return allowTerrain(NativeCaptureWhitelist.rejectionDetail(host, position, state, blockEntity),
                Terrain.BLOCKS.contains(state.getBlock()), state.getDestroySpeed(host, position));
    }

    static @Nullable String allowTerrain(@Nullable String previous, boolean supportedTerrain, float destroySpeed) {
        if (!supportedTerrain || !("not_in_plain_block_whitelist".equals(previous)
                || "not_full_block".equals(previous))) return previous;

        return destroySpeed < 0 ? "unbreakable" : null;
    }

    static boolean seedable(boolean collision, double mass) {
        return collision && Double.isFinite(mass) && mass > 0;
    }
}
