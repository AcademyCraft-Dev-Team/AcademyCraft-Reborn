package org.academy.internal.common.sublevel;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import org.academy.internal.common.erosion.ErodedBlocks;
import org.academy.internal.common.structure.space.NativeStructureView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Objects;

public final class PlotView {
    private PlotView() {
    }

    public static NativeStructureView capture(PlotStorage storage, PlotPos plot, AABB localBounds) {
        Objects.requireNonNull(storage, "storage");
        Objects.requireNonNull(plot, "plot");
        Objects.requireNonNull(localBounds, "localBounds");
        int minX = (int) Math.floor(localBounds.minX);
        int minY = (int) Math.floor(localBounds.minY);
        int minZ = (int) Math.floor(localBounds.minZ);
        int maxX = (int) Math.ceil(localBounds.maxX);
        int maxY = (int) Math.ceil(localBounds.maxY);
        int maxZ = (int) Math.ceil(localBounds.maxZ);
        var cells = new ArrayList<NativeStructureView.Cell>();
        var erosion = new HashMap<BlockPos, ErodedBlocks.Cell>();
        var allFilled = true;
        var position = new BlockPos.MutableBlockPos();
        for (int x = minX; x < maxX; x++) {
            for (int y = minY; y < maxY; y++) {
                for (int z = minZ; z < maxZ; z++) {
                    position.set(x, y, z);
                    var state = storage.blockState(plot, position);
                    if (state.isAir() || !NativeStructureView.isSupportedState(state)) {
                        allFilled = false;
                        continue;
                    }
                    var cell = ErodedBlocks.at(storage.level(), storage.worldPosition(plot, position));
                    if (cell != null && cell.state() == state) erosion.put(position.immutable(), cell);
                    else if (!state.hasBlockEntity() && occluded(storage, plot, position)) continue;
                    if (cells.size() >= NativeStructureView.MAX_CELLS) {
                        throw new IllegalStateException("SubLevel view exceeds " + NativeStructureView.MAX_CELLS + " cells");
                    }
                    cells.add(new NativeStructureView.Cell(position.immutable(), state));
                }
            }
        }
        return cells.isEmpty() ? NativeStructureView.EMPTY
                : new NativeStructureView(cells, allFilled, erosion);
    }

    private static boolean occluded(PlotStorage storage, PlotPos plot, BlockPos local) {
        for (var direction : Direction.values()) {
            var offset = local.relative(direction);
            if (!storage.resident(plot, offset)) {
                return false;
            }
            var neighbor = storage.blockState(plot, offset);
            if (!neighbor.canOcclude() || ErodedBlocks.at(storage.level(), storage.worldPosition(plot, offset)) != null)
                return false;
        }
        return true;
    }
}
