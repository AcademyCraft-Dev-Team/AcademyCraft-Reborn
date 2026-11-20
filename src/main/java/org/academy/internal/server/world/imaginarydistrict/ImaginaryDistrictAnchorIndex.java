package org.academy.internal.server.world.imaginarydistrict;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.academy.AcademyCraft.academy;

final class ImaginaryDistrictAnchorIndex extends SavedData {
    private static final SavedDataType<ImaginaryDistrictAnchorIndex> TYPE = new SavedDataType<>(
            academy("imaginary_district_anchors"), ImaginaryDistrictAnchorIndex::new,
            BlockPos.CODEC.listOf().xmap(ImaginaryDistrictAnchorIndex::new, index -> List.copyOf(index.walls))
    );

    private final Set<BlockPos> walls;

    private ImaginaryDistrictAnchorIndex() {
        this(List.of());
    }

    private ImaginaryDistrictAnchorIndex(List<BlockPos> walls) {
        this.walls = new HashSet<>(walls);
    }

    static ImaginaryDistrictAnchorIndex get(ServerLevel overworld) {
        return overworld.getDataStorage().computeIfAbsent(TYPE);
    }

    void remember(ImaginaryDistrictAnchor anchor) {
        if (walls.add(anchor.wall())) setDirty();
    }

    Stream<BlockPos> walls() {
        return walls.stream();
    }
}
