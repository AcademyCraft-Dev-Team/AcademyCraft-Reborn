package org.academy.api.client.render.post;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;

import java.util.LinkedHashMap;
import java.util.Map;

public final class Phase implements MultiBufferSource, AutoCloseable {
    private final Map<RenderType, ByteBufferBuilder> memory = new LinkedHashMap<>();
    private final Map<RenderType, BufferBuilder> draws = new LinkedHashMap<>();

    public Phase(String name) {
    }

    @Override
    public VertexConsumer getBuffer(RenderType type) {
        return draws.computeIfAbsent(type, layer -> {
            var storage = memory.computeIfAbsent(layer, key -> new ByteBufferBuilder(65536));
            return new BufferBuilder(storage, layer.mode(), layer.format());
        });
    }

    public void draw() {
        try {
            draws.forEach((type, builder) -> {
                var mesh = builder.build();
                if (mesh == null) return;
                if (type.sortOnUpload()) mesh.sortQuads(memory.get(type), RenderSystem.getVertexSorting());
                type.draw(mesh);
            });
        } finally {
            clear();
        }
    }

    public void clear() {
        draws.clear();
        memory.values().forEach(ByteBufferBuilder::clear);
    }

    @Override
    public void close() {
        draws.clear();
        memory.values().forEach(ByteBufferBuilder::close);
        memory.clear();
    }
}
