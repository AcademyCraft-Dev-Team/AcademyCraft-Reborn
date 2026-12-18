package org.academy.api.server.ability;

public interface AbilitySettings {
    <T> T extension(String key, Class<T> type, java.util.function.Supplier<T> defaults);
}
