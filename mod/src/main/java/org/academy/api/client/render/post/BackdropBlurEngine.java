package org.academy.api.client.render.post;

import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.buffers.Std140SizeCalculator;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.resource.RenderTargetDescriptor;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.RenderPassLayouts;
import org.academy.api.client.gui.render.BlurRegion;
import org.academy.api.client.gui.render.PixelBox;
import org.academy.api.client.gui.render.RenderViewport;
import org.academy.api.client.gui.render.UiContext;
import org.academy.api.client.render.Render;
import org.academy.api.client.render.TextureBinding;
import org.academy.api.client.render.UniformBinding;
import org.joml.Vector2f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.IntPredicate;

public final class BackdropBlurEngine {
    private final Pyramid<TextureTarget> pyramid = new Pyramid<>(
            (index, size) -> new TextureTarget(
                    "BackdropBlur-L" + index, size.width(), size.height(), GpuFormat.RGBA8_UNORM, null
            ),
            target -> UiContext.Companion.retire(target::destroyBuffers)
    );
    private @Nullable GpuBuffer ubo;

    private static void copy(GpuTextureView source, GpuTextureView output) {
        Render.runBlitPass(
                output, null, false, false,
                Render.RenderPipelines.BLIT_SCREEN_WITHOUT_BLEND,
                Render.Buffers.getInstance().getFSQuadVBNDC(),
                List.of(new TextureBinding(
                        "Sampler0", source,
                        RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST)
                )),
                List.of()
        );
    }

    private static RenderTargetDescriptor scratch(int w, int h) {
        return new RenderTargetDescriptor(
                w,
                h,
                new RenderTargetDescriptor.TextureProperties(null, GpuFormat.RGBA8_UNORM),
                null
        );
    }

    public int capacity() {
        return pyramid.capacity();
    }

    public int activeLevels() {
        return pyramid.activeLevels();
    }

    public void close() {
        pyramid.clear(TextureTarget::destroyBuffers);
        if (ubo != null) ubo.close();
        ubo = null;
    }

    public void capture(GpuTextureView source, float maxRadius, RenderViewport viewport, float guiScale, boolean retainCapacity) {
        pyramid.capture(viewport.getWidth(), viewport.getHeight(), maxRadius, guiScale, retainCapacity, i -> {
            if (i != 0) return filterLevel(i);
            var original = pyramid.levels.getFirst().getColorTextureView();
            if (original == null) return false;
            copy(source, original);
            return true;
        });
    }

    private boolean filterLevel(int index) {
        var prev = pyramid.levels.get(index - 1).getColorTextureView();
        return prev != null && blurDown(pyramid.levels.get(index), prev, pyramid.sigma * index);
    }

    public boolean fillRegion(GpuTextureView target, BlurRegion region, RenderViewport viewport, Vector4f tint, boolean first) {
        var box = region.writeBox(viewport);
        var ready = pyramid.readySpan(region.getRadius());
        if (box.isEmpty() || ready.isEmpty()) return false;
        var span = ready.get();
        var lo = pyramid.levels.get(span.lo()).getColorTextureView();
        var hi = pyramid.levels.get(span.hi()).getColorTextureView();
        if (lo == null || hi == null) return false;

        var bounds = region.getBounds();
        writeBackdropUniforms(
                bounds.getLeft() / viewport.getLogicalWidth(),
                1f - bounds.getBottom() / viewport.getLogicalHeight(),
                bounds.getWidth() / viewport.getLogicalWidth(),
                bounds.getHeight() / viewport.getLogicalHeight(),
                tint,
                viewport.getWidth(),
                viewport.getHeight(),
                span.frac()
        );

        if (first) {
            var original = pyramid.levels.getFirst().getColorTextureView();
            if (original == null) return false;
            replace(target, lo, hi, original, box, viewport.getHeight());
            return true;
        }
        return withSnapshot(target, viewport, view -> replace(target, lo, hi, view, box, viewport.getHeight()));
    }

    public boolean withSnapshot(GpuTextureView target, RenderViewport viewport, Consumer<GpuTextureView> action) {
        var desc = scratch(viewport.getWidth(), viewport.getHeight());
        var snapshot = Render.Buffers.getResourcePool().acquire(desc);
        try {
            var view = snapshot.getColorTextureView();
            if (view == null) return false;
            copy(target, view);
            action.accept(view);
            return true;
        } finally {
            Render.Buffers.getResourcePool().release(desc, snapshot);
        }
    }

    private void replace(GpuTextureView target, GpuTextureView lo, GpuTextureView hi,
                         GpuTextureView previous, PixelBox box, int height) {
        var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        try (var rp = encoder.createRenderPass(
                () -> "Backdrop fillRegion -> " + target, RenderPassLayouts.COLOR_ONLY, target, Optional.empty()
        )) {
            rp.setPipeline(RenderSystem.getCompiledPipeline(Render.RenderPipelines.BACKDROP_SAMPLE, rp.activeSubpass()));
            rp.setUniform("Sampler0", lo, sampler);
            rp.setUniform("Sampler1", hi, sampler);
            rp.setUniform("Sampler2", previous, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            rp.setUniform("BackdropInfo", requireUbo().slice());
            rp.setVertexBuffer(0, Render.Buffers.getInstance().getFSQuadVBNDC().slice());
            var seq = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
            rp.setIndexBuffer(seq.getBuffer(6), seq.type());
            rp.enableScissor(box.getLeft(), height - box.getBottom(), box.getWidth(), box.getHeight());
            rp.drawIndexed(6, 1, 0, 0, 0);
            rp.disableScissor();
        }
    }

    private boolean blurDown(TextureTarget out, GpuTextureView source, float radius) {
        var w = out.width;
        var h = out.height;
        var desc = scratch(w, h);
        var swap = Render.Buffers.getResourcePool().acquire(desc);
        try {
            var swapView = swap.getColorTextureView();
            if (swapView == null) return false;
            var blurUboSlice = Render.BlurUniforms.getBlurUniformsBuffer().slice();
            var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
            var uniforms = List.of(new UniformBinding("BlurInfo", blurUboSlice));
            var outColor = out.getColorTextureView();
            if (outColor == null) return false;

            Render.BlurUniforms.writeBlurUniforms(new Vector2f(w, h), 1f, 0f, radius);
            Render.runBlitPass(
                    swapView, null, false, false,
                    Render.RenderPipelines.UI_GAUSSIAN_BLUR,
                    Render.Buffers.getInstance().getFSQuadVBNDC(),
                    List.of(new TextureBinding("Sampler0", source, sampler)), uniforms
            );
            Render.BlurUniforms.writeBlurUniforms(new Vector2f(w, h), 0f, 1f, radius);
            Render.runBlitPass(
                    outColor, null, false, false,
                    Render.RenderPipelines.UI_GAUSSIAN_BLUR,
                    Render.Buffers.getInstance().getFSQuadVBNDC(),
                    List.of(new TextureBinding("Sampler0", swapView, sampler)), uniforms
            );
            return true;
        } finally {
            Render.Buffers.getResourcePool().release(desc, swap);
        }
    }

    private GpuBuffer requireUbo() {
        if (ubo != null) return ubo;
        var uboUsage = GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST;
        var buffer = RenderSystem.getDevice().createBuffer(
                () -> "BackdropBlur UBO", uboUsage, BackdropUniforms.UBO_SIZE
        );
        ubo = buffer;
        return buffer;
    }

    private void writeBackdropUniforms(
            float rectX, float rectY, float rectW, float rectH,
            Vector4f tint,
            float outW, float outH,
            float levelLerp
    ) {
        var buffer = requireUbo();
        try (var stack = MemoryStack.stackPush()) {
            var builder = Std140Builder.onStack(stack, BackdropUniforms.UBO_SIZE);
            new BackdropUniforms(
                    new Vector4f(rectX, rectY, rectW, rectH),
                    tint,
                    new Vector2f(outW, outH),
                    levelLerp,
                    0f
            ).write(builder);
            RenderSystem.getDevice().createCommandEncoder().writeToBuffer(buffer.slice(), builder.get());
        }
    }

    public static final class Pyramid<T> {
        private final List<T> levels = new ArrayList<>();
        private final BiFunction<Integer, BackdropBlur.Size, T> allocate;
        private final Consumer<T> retire;
        private int width;
        private int height;
        private int active;
        private float sigma;

        public Pyramid(BiFunction<Integer, BackdropBlur.Size, T> allocate, Consumer<T> retire) {
            this.allocate = allocate;
            this.retire = retire;
        }

        public int capacity() {
            return levels.size();
        }

        public int activeLevels() {
            return active;
        }

        public Optional<BackdropBlur.LevelSpan> readySpan(float radius) {
            if (radius <= 0f || !Float.isFinite(radius) || active == 0) return Optional.empty();
            var count = BackdropBlur.layersFor(radius, sigma);
            if (count > active) return Optional.empty();
            return Optional.of(BackdropBlur.levelSpan(radius, sigma, count));
        }

        public void capture(int width, int height, float maxRadius, float guiScale, boolean retainCapacity, IntPredicate write) {
            active = 0;
            if (maxRadius <= 0f || !Float.isFinite(maxRadius) || width <= 0 || height <= 0) return;
            sigma = BackdropBlur.SIGMA_SCALE * guiScale;
            var count = BackdropBlur.layersFor(maxRadius, sigma);
            if (this.width != width || this.height != height || !retainCapacity) {
                clear(retire);
                this.width = width;
                this.height = height;
            }
            if (count > capacity()) {
                var sizes = BackdropBlur.pyramidSize(width, height, count);
                for (int i = capacity(); i < count; i++) levels.add(allocate.apply(i, sizes.get(i)));
            }
            while (active < count && write.test(active)) active++;
        }

        private void clear(Consumer<T> release) {
            active = 0;
            levels.forEach(release);
            levels.clear();
        }
    }

    private record BackdropUniforms(
            Vector4f regionRect,
            Vector4f tint,
            Vector2f outSize,
            float levelLerp,
            float cornerRadius
    ) {
        static final int UBO_SIZE = new Std140SizeCalculator()
                .putVec4().putVec4().putVec2().putFloat().putFloat().get();

        void write(Std140Builder builder) {
            builder.putVec4(regionRect).putVec4(tint).putVec2(outSize)
                    .putFloat(levelLerp).putFloat(cornerRadius);
        }
    }
}
