package org.academy.api.server.entity;

import net.minecraft.world.entity.Entity;
import org.jspecify.annotations.Nullable;

public interface VitalSuppressionLease extends AutoCloseable {

    default @Nullable Entity subject() {
        return null;
    }

    boolean isActive();

    boolean refresh(int durationTicks);

    @Override
    void close();
}
