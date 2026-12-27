package org.academy.api.server.ability;

import net.minecraft.resources.ResourceLocation;

import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;

public final class PlayerExtensionData {
    public record Key<T>(
            ResourceLocation id,
            Class<T> type,
            Supplier<T> defaultFactory,
            Predicate<T> repairer
    ) {
        public Key {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(defaultFactory, "defaultFactory");
            Objects.requireNonNull(repairer, "repairer");
        }
    }

    private static final Map<ResourceLocation, Key<?>> REGISTERED = new ConcurrentHashMap<>();
    private static final Map<String, String> SKILL_ALIASES = new ConcurrentHashMap<>();
    private static final Map<String, String> INHERITED_PROFICIENCIES = new ConcurrentHashMap<>();

    public static void registerSkillAlias(String oldPath, String newPath) {
        SKILL_ALIASES.put(oldPath, newPath);
    }

    public static String resolveSkillPath(String path) {
        return SKILL_ALIASES.getOrDefault(path, path);
    }

    public static void inheritProficiency(ResourceLocation source, ResourceLocation target) {
        INHERITED_PROFICIENCIES.put(source.toString(), target.toString());
    }

    public static Map<String, String> inheritedProficiencies() {
        return Map.copyOf(INHERITED_PROFICIENCIES);
    }

    private PlayerExtensionData() {
    }

    public static <T> Key<T> register(
            ResourceLocation id,
            Class<T> type,
            Supplier<T> defaultFactory,
            Predicate<T> repairer
    ) {
        var key = new Key<>(id, type, defaultFactory, repairer);
        var existing = REGISTERED.putIfAbsent(id, key);
        if (existing != null) {
            if (existing.type().equals(type)) {
                @SuppressWarnings("unchecked")
                var typed = (Key<T>) existing;
                return typed;
            }
            throw new IllegalStateException("Conflicting player extension registration: " + id);
        }
        return key;
    }

    public static Collection<Key<?>> all() {
        return REGISTERED.values();
    }
}
