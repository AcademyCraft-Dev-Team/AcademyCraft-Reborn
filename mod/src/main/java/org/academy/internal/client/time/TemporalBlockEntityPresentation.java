package org.academy.internal.client.time;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import org.academy.api.server.time.TemporalAccumulator;
import org.academy.internal.common.network.TemporalVisualFields;
import org.academy.internal.common.util.WeakIdentityMap;

public final class TemporalBlockEntityPresentation {
    private static WeakIdentityMap<BlockEntity, TemporalAccumulator> clocks = new WeakIdentityMap<>();

    private TemporalBlockEntityPresentation() {
    }

    static void reset() {
        clocks = new WeakIdentityMap<>();
    }

    public static void tick(ClientLevel level, TickingBlockEntity ticker) {
        var pos = ticker.getPos();
        double scale = scale(level, pos);
        if (scale == 1.0D) {
            ticker.tick();
            return;
        }
        if (scale == 0.0D) return;
        var block = level.getBlockEntity(pos);
        int ticks = block == null ? 1 : clocks.computeIfAbsent(block, ignored -> new TemporalAccumulator()).advance(scale, 8);
        for (int i = 0; i < ticks && !ticker.isRemoved(); i++) ticker.tick();
    }

    public static float phase(BlockEntity block, float partialTick) {
        if (!(block.getLevel() instanceof ClientLevel level)) return partialTick;
        double scale = scale(level, block.getBlockPos());
        if (scale == 0.0D) return 1.0F;
        if (scale >= 1.0D) return partialTick;
        var clock = clocks.get(block);
        var credit = clock == null ? 0.0D : clock.credit();
        return (float) Math.clamp(credit + partialTick * scale, 0.0D, 1.0D);
    }

    private static double scale(ClientLevel level, BlockPos pos) {
        return TemporalSpatialPresentation.scale(level, TemporalVisualFields.BLOCK_ENTITY,
                pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
    }
}
