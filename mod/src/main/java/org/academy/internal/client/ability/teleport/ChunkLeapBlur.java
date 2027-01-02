package org.academy.internal.client.ability.teleport;

import com.mojang.blaze3d.pipeline.TextureTarget;
import net.minecraft.client.Minecraft;
import org.academy.AcademyCraft;
import org.academy.api.client.render.Render;
import org.academy.api.client.render.TextureBinding;
import org.academy.api.client.render.UniformBinding;
import org.academy.api.client.render.gpu.BindGroupLayout;
import org.academy.api.client.render.gpu.ColorTargetState;
import org.academy.api.client.render.gpu.FilterMode;
import org.academy.api.client.render.gpu.GpuBuffer;
import org.academy.api.client.render.gpu.GpuFormat;
import org.academy.api.client.render.gpu.Graphics;
import org.academy.api.client.render.gpu.RenderPipeline;
import org.academy.api.client.render.gpu.Std140Builder;
import org.academy.api.client.render.gpu.UniformType;
import org.academy.api.client.render.post.PostEffect;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryStack;
import java.util.List;

public final class ChunkLeapBlur {
    private static final RenderPipeline BLUR = RenderPipeline.builder(Render.RenderPipelines.BLIT_SCREEN_SNIPPET)
            .withLocation(AcademyCraft.academy("pipeline/chunk_leap"))
            .withFragmentShader(AcademyCraft.academy("core/chunk_leap"))
            .withBindGroupLayout(BindGroupLayout.builder().withUniform("Departure", UniformType.COMBINED_IMAGE_SAMPLER).withUniform("Arrival", UniformType.COMBINED_IMAGE_SAMPLER)
                    .withUniform("Transition", UniformType.UNIFORM_BUFFER).build())
            .withColorTargetState(ColorTargetState.DEFAULT)
            .build();
    private static @Nullable TextureTarget departure;
    private static @Nullable GpuBuffer uniform;

    private ChunkLeapBlur() {
    }

    static boolean capture() {

        var scene = PostEffect.MAIN_SCENE;
        var source = Graphics.colorTexture(scene);
        if (source == null || scene.width < 1 || scene.height < 1) return false;
        try {
            departure = Graphics.target("Chunk leap departure", scene.width, scene.height, GpuFormat.RGBA8_UNORM, null);
            var device = Graphics.getDevice();
            uniform = device.createBuffer(() -> "Chunk leap transition",
                    GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, 16);
            device.createCommandEncoder().copyTextureToTexture(source, Graphics.colorTexture(departure),
                    0, 0, 0, 0, 0, scene.width, scene.height);
            return true;
        } catch (RuntimeException error) {
            release();
            AcademyCraft.LOGGER.warn("Could not capture chunk leap scene; using normal dimension loading", error);
            return false;
        }
    }

    static void draw(float strength, float reveal, float seconds) {
        var target = Graphics.colorView(Minecraft.getInstance().getMainRenderTarget());
        var current = Graphics.colorView(PostEffect.MAIN_SCENE);
        var previous = departure == null ? null : Graphics.colorView(departure);
        if (target == null || current == null || previous == null || uniform == null) return;
        try (var stack = MemoryStack.stackPush()) {
            var data = Std140Builder.onStack(stack, 16);
            data.putVec4(strength, reveal, seconds, 0);
            Graphics.getDevice().createCommandEncoder().writeToBuffer(uniform.slice(), data.get());
        }
        var sampler = Graphics.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        Render.runBlitPass(target, BLUR, Render.Buffers.getInstance().getFSQuadVBNDC(),
                List.of(new TextureBinding("Departure", previous, sampler),
                        new TextureBinding("Arrival", current, sampler)),
                List.of(new UniformBinding("Transition", uniform.slice())), false);
    }

    static void release() {
        if (departure != null) departure.destroyBuffers();
        if (uniform != null) uniform.close();
        departure = null;
        uniform = null;
    }
}
