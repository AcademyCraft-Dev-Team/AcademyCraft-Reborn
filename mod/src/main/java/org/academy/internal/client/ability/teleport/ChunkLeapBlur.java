package org.academy.internal.client.ability.teleport;

import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.render.Render;
import org.academy.api.client.render.TextureBinding;
import org.academy.api.client.render.UniformBinding;
import org.academy.api.client.render.post.PostEffect;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryStack;

import java.util.List;

@EventBusSubscriber(Dist.CLIENT)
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

    @SubscribeEvent
    public static void register(RegisterRenderPipelinesEvent event) {
        event.registerStaticPipeline(BLUR, RenderPassLayouts.COLOR_ONLY);
    }

    static boolean capture() {

        var scene = PostEffect.MAIN_SCENE;
        var source = scene.getColorTexture();
        if (source == null || scene.width < 1 || scene.height < 1) return false;
        try {
            departure = new TextureTarget("Chunk leap departure", scene.width, scene.height, GpuFormat.RGBA8_UNORM, null);
            var device = RenderSystem.getDevice();
            uniform = device.createBuffer(() -> "Chunk leap transition",
                    GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, 16);
            device.createCommandEncoder().copyTextureToTexture(source, departure.getColorTexture(),
                    0, 0, 0, 0, 0, scene.width, scene.height);
            return true;
        } catch (RuntimeException error) {
            release();
            AcademyCraft.LOGGER.warn("Could not capture chunk leap scene; using normal dimension loading", error);
            return false;
        }
    }

    static void draw(float strength, float reveal, float seconds) {
        var target = Minecraft.getInstance().gameRenderer.mainRenderTarget().getColorTextureView();
        var current = PostEffect.MAIN_SCENE.getColorTextureView();
        var previous = departure == null ? null : departure.getColorTextureView();
        if (target == null || current == null || previous == null || uniform == null) return;
        try (var stack = MemoryStack.stackPush()) {
            var data = Std140Builder.onStack(stack, 16);
            data.putVec4(strength, reveal, seconds, 0);
            RenderSystem.getDevice().createCommandEncoder().writeToBuffer(uniform.slice(), data.get());
        }
        var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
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
