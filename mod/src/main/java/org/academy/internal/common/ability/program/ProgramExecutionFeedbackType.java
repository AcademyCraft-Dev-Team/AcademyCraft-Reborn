package org.academy.internal.common.ability.program;

public enum ProgramExecutionFeedbackType {
    SAVED,
    STARTED,
    COMPLETED,
    CANCELLED,
    ERROR;

    public static ProgramExecutionFeedbackType fromOrdinal(int ordinal) {
        var values = values();
        return ordinal >= 0 && ordinal < values.length ? values[ordinal] : ERROR;
    }
}
