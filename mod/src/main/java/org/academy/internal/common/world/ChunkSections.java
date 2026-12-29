package org.academy.internal.common.world;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.chunk.LevelChunkSection;

public final class ChunkSections {
    private ChunkSections() {
    }

    public static LevelChunkSection copy(LevelChunkSection section) {
        var source = section.getStates();
        var states = source.recreate();
        var buffer = new FriendlyByteBuf(Unpooled.buffer(source.getSerializedSize()));
        try {
            source.write(buffer);
            states.read(buffer);
        } finally {
            buffer.release();
        }
        return new LevelChunkSection(states, section.getBiomes());
    }
}
