package org.academy.api.client.render.gpu;

import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.resources.ResourceLocation;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.function.Consumer;

public final class RenderPipeline {
    private final ResourceLocation location;
    final ResourceLocation vertex;
    final ResourceLocation fragment;
    final Map<String, UniformType> uniforms;
    final Map<String, String> defines;
    private final List<@Nullable VertexFormat> bindings;
    private final VertexFormat.Mode topology;
    final ColorTargetState color;
    final @Nullable DepthStencilState depth;
    final boolean cull;
    final PolygonMode mode;

    private RenderPipeline(Builder builder) {
        location = Objects.requireNonNull(builder.location);
        vertex = Objects.requireNonNull(builder.vertex, "Missing vertex shader " + location);
        fragment = Objects.requireNonNull(builder.fragment, "Missing fragment shader " + location);
        uniforms = Map.copyOf(builder.uniforms);
        defines = Map.copyOf(builder.defines);
        bindings = Collections.unmodifiableList(new ArrayList<>(builder.bindings));
        topology = builder.topology;
        color = builder.color;
        depth = builder.depth;
        cull = builder.cull;
        mode = builder.mode;
    }

    public boolean isCull() {
        return cull;
    }

    public Map<String, String> getShaderDefines() {
        return defines;
    }

    public ResourceLocation getLocation() {
        return location;
    }

    public @Nullable DepthStencilState getDepthStencilState() {
        return depth;
    }

    public ColorTargetState getColorTargetState() {
        return color;
    }

    public Map<String, UniformType> getUniforms() {
        return uniforms;
    }

    public VertexFormat.Mode getPrimitiveTopology() {
        return topology;
    }

    public List<@Nullable VertexFormat> getVertexFormatBindings() {
        return bindings;
    }

    public @Nullable VertexFormat getVertexFormatBinding(int slot) {
        return slot >= bindings.size() ? null : bindings.get(slot);
    }

    public Builder toBuilder() {
        var result = new Builder();
        result.location = location;
        result.vertex = vertex;
        result.fragment = fragment;
        result.uniforms.putAll(uniforms);
        result.defines.putAll(defines);
        result.bindings.addAll(bindings);
        result.topology = topology;
        result.color = color;
        result.depth = depth;
        result.cull = cull;
        result.mode = mode;
        return result;
    }

    public static Builder builder(Snippet... snippets) {
        Builder builder = new Builder();
        for (var snippet : snippets) {
            for (var change : snippet.changes) change.accept(builder);
        }
        return builder;
    }

    public static final class Snippet {
        private final List<Consumer<Builder>> changes;

        private Snippet(Builder source) {
            changes = List.copyOf(source.changes);
        }
    }

    public static final class Builder {
        private @Nullable ResourceLocation location;
        private @Nullable ResourceLocation vertex;
        private @Nullable ResourceLocation fragment;
        private final Map<String, UniformType> uniforms = new LinkedHashMap<>();
        private final Map<String, String> defines = new LinkedHashMap<>();
        private final List<@Nullable VertexFormat> bindings = new ArrayList<>();
        private final List<Consumer<Builder>> changes = new ArrayList<>();
        private VertexFormat.Mode topology = VertexFormat.Mode.TRIANGLES;
        private ColorTargetState color = ColorTargetState.DEFAULT;
        private @Nullable DepthStencilState depth;
        private boolean cull = true;
        private PolygonMode mode = PolygonMode.FILL;

        public Builder withLocation(ResourceLocation id) {
            location = id;
            return this;
        }

        public Builder withVertexShader(ResourceLocation id) {
            vertex = id;
            changes.add(builder -> builder.withVertexShader(id));
            return this;
        }

        public Builder withFragmentShader(ResourceLocation id) {
            fragment = id;
            changes.add(builder -> builder.withFragmentShader(id));
            return this;
        }

        public Builder withBindGroupLayout(BindGroupLayout layout) {
            uniforms.putAll(layout.entries());
            changes.add(builder -> builder.withBindGroupLayout(layout));
            return this;
        }

        public Builder withPrimitiveTopology(VertexFormat.Mode value) {
            topology = value;
            changes.add(builder -> builder.withPrimitiveTopology(value));
            return this;
        }

        public Builder withVertexBinding(int slot, VertexFormat layout) {
            while (bindings.size() <= slot) bindings.add(null);
            bindings.set(slot, layout);
            changes.add(builder -> builder.withVertexBinding(slot, layout));
            return this;
        }

        public Builder withCull(boolean enabled) {
            cull = enabled;
            changes.add(builder -> builder.withCull(enabled));
            return this;
        }

        public Builder withPolygonMode(PolygonMode value) {
            mode = value;
            changes.add(builder -> builder.withPolygonMode(value));
            return this;
        }

        public Builder withColorTargetState(ColorTargetState state) {
            color = state;
            changes.add(builder -> builder.withColorTargetState(state));
            return this;
        }

        public Builder withDepthStencilState(DepthStencilState state) {
            return withDepthStencilState(Optional.of(state));
        }

        public Builder withDepthStencilState(Optional<DepthStencilState> state) {
            depth = state.orElse(null);
            changes.add(builder -> builder.withDepthStencilState(state));
            return this;
        }

        public Builder withShaderDefine(String name) {
            return withShaderDefine(name, "1");
        }

        public Builder withShaderDefine(String name, Object value) {
            defines.put(name, value.toString());
            changes.add(builder -> builder.withShaderDefine(name, value));
            return this;
        }

        public Snippet buildSnippet() {
            return new Snippet(this);
        }

        public RenderPipeline build() {
            return new RenderPipeline(this);
        }
    }
}
