package org.academy.api.server.entity;

/** One source-owned, refreshable healing-suppression contribution. */
public interface VitalSuppressionLease extends AutoCloseable {
    boolean isActive();
    boolean refresh(int durationTicks);
    @Override void close();
}
