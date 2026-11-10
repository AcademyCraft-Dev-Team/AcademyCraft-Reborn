package org.academy.api.server.entity;

import net.minecraft.world.entity.Entity;
import org.jspecify.annotations.Nullable;

/** One source-owned, refreshable healing-suppression contribution. */
public interface VitalSuppressionLease extends AutoCloseable {
    /** Current authoritative subject after a supported spatial transfer, or null for external leases. */
    default @Nullable Entity subject() { return null; }
    boolean isActive();
    boolean refresh(int durationTicks);
    @Override void close();
}
