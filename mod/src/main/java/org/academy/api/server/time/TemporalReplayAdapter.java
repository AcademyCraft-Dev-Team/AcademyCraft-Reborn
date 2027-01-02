package org.academy.api.server.time;

import net.minecraft.world.entity.Entity;
import org.jspecify.annotations.Nullable;

public interface TemporalReplayAdapter {
    int MAX_SAMPLE_BYTES = 4096;

    byte @Nullable [] capture(Entity entity);

    boolean restore(Entity entity, byte[] value);

    interface Registration extends AutoCloseable {
        @Override
        void close();
    }
}
