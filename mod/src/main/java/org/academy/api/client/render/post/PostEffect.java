package org.academy.api.client.render.post;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import org.academy.api.client.render.Render;
import org.academy.api.client.render.TextureBinding;
import org.academy.api.client.render.gpu.FilterMode;
import org.academy.api.client.render.gpu.GpuFormat;
import org.academy.api.client.render.gpu.Graphics;
import org.joml.Vector4f;

import java.util.List;

public final class PostEffect {
    public static final RenderTarget MAIN_SCENE;
    public static final Phase PRE_PHASE = new Phase("pre");
    public static final Phase POST_PHASE = new Phase("post");

    static {
        var mc = Minecraft.getInstance();
        var mainRenderTarget = mc.getMainRenderTarget();
        MAIN_SCENE = Graphics.target(
                null, mainRenderTarget.width, mainRenderTarget.height, GpuFormat.RGBA8_UNORM, GpuFormat.D32_FLOAT
        );
    }

    private PostEffect() {
    }

    public static void resize(int width, int height) {
        MAIN_SCENE.resize(width, height, Minecraft.ON_OSX);
    }

    public static void pre() {
        var mc = Minecraft.getInstance();
        var mainRenderTarget = mc.getMainRenderTarget();
        try (var sceneColorView = Graphics.colorView(MAIN_SCENE);
             var sceneDepthView = Graphics.depthView(MAIN_SCENE);
             var main = Graphics.colorView(mainRenderTarget)) {
            if (main == null || sceneColorView == null || sceneDepthView == null) return;

            Graphics.getDevice().createCommandEncoder().clearColorAndDepthTextures(sceneColorView.texture(), new Vector4f(0), sceneDepthView.texture(), 1);
            Render.runBlitPass(
                    sceneColorView, Render.RenderPipelines.BLIT_SCREEN_WITHOUT_BLEND,
                    Render.Buffers.getInstance().getFSQuadVBNDC(),
                    List.of(new TextureBinding("Sampler0", main, Graphics.getSamplerCache().getClampToEdge(FilterMode.NEAREST))),
                    List.of(),
                    false
            );
        }
        PRE_PHASE.draw();
    }

    public static void post() {
        POST_PHASE.draw();
    }

    public static Phase getPre() {
        return PRE_PHASE;
    }

    public static Phase getPost() {
        return POST_PHASE;
    }

    public static void close() {
        PRE_PHASE.close();
        POST_PHASE.close();
        MAIN_SCENE.destroyBuffers();
    }
}
