package org.academy.api.server.ability;

import java.util.function.Supplier;

public interface AbilitySettings {
    <T> T extension(String key, Class<T> type, Supplier<T> defaults);
}
