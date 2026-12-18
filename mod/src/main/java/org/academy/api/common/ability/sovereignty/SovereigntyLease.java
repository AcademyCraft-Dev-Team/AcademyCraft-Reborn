package org.academy.api.common.ability.sovereignty;

@FunctionalInterface
public interface SovereigntyLease extends AutoCloseable {
    void release();

    @Override
    default void close() {
        release();
    }
}
