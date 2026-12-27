package org.academy.api.client.ability.program;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

public final class ProgramNodeEditorOptions {
    private static final int MAX_OPTIONS = 512;
    private static final Map<ResourceLocation, Provider> PROVIDERS = new ConcurrentHashMap<>();

    private ProgramNodeEditorOptions() {
    }

    public static Registration register(ResourceLocation nodeType, Provider provider) {
        Objects.requireNonNull(nodeType, "nodeType");
        Objects.requireNonNull(provider, "provider");
        if (PROVIDERS.putIfAbsent(nodeType, provider) != null) {
            throw new IllegalStateException(
                    "A dynamic program editor provider is already registered for " + nodeType);
        }
        return () -> PROVIDERS.remove(nodeType, provider);
    }

    public static List<Option> options(
            ResourceLocation nodeType,
            @Nullable String field,
            @Nullable JsonElement currentValue
    ) {
        Objects.requireNonNull(nodeType, "nodeType");
        if (field == null || field.isBlank()) return List.of();
        var provider = PROVIDERS.get(nodeType);
        if (provider == null) return List.of();
        var supplied = provider.options(field,
                currentValue == null ? null : currentValue.deepCopy());
        if (supplied.isEmpty()) return List.of();
        if (supplied.size() > MAX_OPTIONS) {
            throw new IllegalArgumentException(
                    "Dynamic program editor options exceed the " + MAX_OPTIONS + " entry limit");
        }
        return supplied.stream().map(ProgramNodeEditorOptions::copy).toList();
    }

    private static Option copy(Option option) {
        Objects.requireNonNull(option, "dynamic program editor option");
        return new Option(option.value(), option.label().copy());
    }

    @FunctionalInterface
    public interface Provider {
        List<Option> options(String field, @Nullable JsonElement currentValue);
    }

    @FunctionalInterface
    public interface Registration extends AutoCloseable {
        @Override
        void close();
    }

    public record Option(JsonPrimitive value, Component label) {
        public Option {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(label, "label");
            value = value.deepCopy();
            label = label.copy();
        }

        @Override
        public JsonPrimitive value() {
            return value.deepCopy();
        }

        @Override
        public Component label() {
            return label.copy();
        }
    }
}
