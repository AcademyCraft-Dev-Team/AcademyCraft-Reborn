package org.academy.internal.common.world;

import net.minecraft.world.level.chunk.LevelChunkSection;

public final class ChunkSections {
    private ChunkSections() {
    }

    public static LevelChunkSection copy(LevelChunkSection section) {
        return new LevelChunkSection(section.getStates().copy(), section.getBiomes());
    }
}
