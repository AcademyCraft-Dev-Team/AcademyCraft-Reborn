package org.academy.api.common.sync;

import java.util.Objects;

public record SyncField<V>(SyncKey key, DataType<V> type) {
    public SyncField {
        Objects.requireNonNull(key);
        Objects.requireNonNull(type);
    }
}
