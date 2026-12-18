package org.academy.api.server.entity;

public enum EntityExecutionState {
    PREPARING,
    COMMITTED,
    VERIFIED,
    PENDING_EXTERNAL_CLEANUP,
    PENDING_CLIENT_CLEANUP,
    CANCELLED,
    FAILED
}
