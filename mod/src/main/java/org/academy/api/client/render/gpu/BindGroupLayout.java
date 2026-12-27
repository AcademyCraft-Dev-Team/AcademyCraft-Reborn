package org.academy.api.client.render.gpu;

import java.util.LinkedHashMap;
import java.util.Map;

public record BindGroupLayout(Map<String, UniformType> entries) {
    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private final Map<String, UniformType> entries = new LinkedHashMap<>();

        public Builder withUniform(String name, UniformType type) {
            entries.put(name, type);
            return this;
        }

        public BindGroupLayout build() {
            return new BindGroupLayout(Map.copyOf(entries));
        }
    }
}
