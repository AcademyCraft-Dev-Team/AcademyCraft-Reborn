package org.academy.internal.client.render.erosion;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.state.BlockState;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.erosion.ErodedBlocks;
import org.jspecify.annotations.Nullable;
import java.util.BitSet;

public final class ErosionRegion {
    public static final ErosionRegion EMPTY = new ErosionRegion();
    private final Long2ObjectOpenHashMap<ErodedBlocks.Cell> cells = new Long2ObjectOpenHashMap<>();
    private final BitSet near = new BitSet();
    private ErosionRegion() {
    }

    public static ErosionRegion capture(ClientLevel level, long section) {
        int sx = SectionPos.x(section), sz = SectionPos.z(section);
        int x0 = sx << 4, y0 = SectionPos.y(section) << 4, z0 = sz << 4;
        var result = EMPTY;
        for (int x = sx - 1; x <= sx + 1; x++)
            for (int z = sz - 1; z <= sz + 1; z++) {
                var chunk = level.getChunkSource().getChunkNow(x, z);
                if (chunk == null) continue;
                var data = chunk.getExistingDataOrNull(AttachmentTypes.ERODED_CELLS.get());
                if (data == null) continue;
                for (var entry : data.cells().entrySet()) {
                    long key = entry.getKey();
                    int dx = BlockPos.getX(key) - x0, dy = BlockPos.getY(key) - y0, dz = BlockPos.getZ(key) - z0;
                    if (dx < -2 || dx > 17 || dy < -2 || dy > 17 || dz < -2 || dz > 17) continue;
                    if (result == EMPTY) result = new ErosionRegion();
                    result.cells.put(key, entry.getValue());
                    for (int i = Math.max(0, dx - 1); i <= Math.min(15, dx + 1); i++)
                        for (int j = Math.max(0, dy - 1); j <= Math.min(15, dy + 1); j++)
                            for (int k = Math.max(0, dz - 1); k <= Math.min(15, dz + 1); k++)
                                result.near.set(i << 8 | k << 4 | j);
                }
            }
        return result;
    }

    public static ErodedBlocks.@Nullable Cell cell(BlockAndTintGetter level, BlockPos pos, BlockState state) {
        var cell = level instanceof View view ? view.academy$erosion().cells.get(pos.asLong())
                : ErodedBlocks.at(level, pos);
        return cell != null && cell.state() == state ? cell : null;
    }

    public boolean near(BlockPos pos) {
        return this != EMPTY && near.get(SectionPos.sectionRelativePos(pos));
    }

    public interface Capture {
        void academy$capture(ClientLevel level, long section);
    }

    public interface View {
        ErosionRegion academy$erosion();
    }
}
