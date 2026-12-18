package org.academy.api.common.structure;

public enum StructureWriteResult {
    APPLIED,

    CONFLICT,

    REJECTED,
    OUT_OF_BOUNDS,

    NOT_READY,

    RECOVERY_REQUIRED
}
