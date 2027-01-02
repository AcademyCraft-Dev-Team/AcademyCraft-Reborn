package org.academy.api.client.render.gpu;

import java.nio.ByteBuffer;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

public class GpuDevice implements AutoCloseable {
    private final Map<RenderPipeline, CompiledRenderPipeline> programs = new IdentityHashMap<>();
    private final CommandEncoder encoder = new CommandEncoder();
    private static final DeviceInfo INFO = new DeviceInfo(false, 1.0);

    public record DeviceInfo(boolean isZZeroToOne, double timestampPeriod) {}

    public DeviceInfo getDeviceInfo() {
        return INFO;
    }

    public CommandEncoder createCommandEncoder() {
        return encoder;
    }

    public GpuBuffer createBuffer(Supplier<String> name, int usage, long size) {
        return new GpuBuffer(usage, size);
    }

    public GpuBuffer createBuffer(Supplier<String> name, int usage, ByteBuffer bytes) {
        var buffer = createBuffer(name, usage, bytes.remaining());
        try {
            createCommandEncoder().writeToBuffer(buffer.slice(), bytes);
            return buffer;
        } catch (Throwable failure) {
            try {
                buffer.close();
            } catch (Throwable closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
    }

    public GpuTexture createTexture(Supplier<String> label, int usage, GpuFormat format, int width, int height, int layers, int mips) {
        return createTexture(label.get(), usage, format, width, height, layers, mips);
    }

    public GpuTexture createTexture(String label, int usage, GpuFormat format, int width, int height, int layers, int mips) {
        if (layers != 1) throw new IllegalArgumentException("Expected 2D texture " + label);
        return GpuTexture.create(format, width, height, mips);
    }

    public GpuTextureView createTextureView(GpuTexture texture) {
        return new GpuTextureView(texture);
    }

    public GpuSampler createSampler(AddressMode u, AddressMode v, FilterMode min, FilterMode mag, int anisotropy, OptionalDouble maxLod) {
        return new GpuSampler(u, v, min, mag, maxLod);
    }

    public GpuQueryPool createTimestampQueryPool(int size) {
        return new GpuQueryPool(size);
    }

    CompiledRenderPipeline compiled(RenderPipeline pipeline) {
        return programs.computeIfAbsent(pipeline, p -> new CompiledRenderPipeline(p, null));
    }

    public CompletableFuture<PendingPipeline> compilePipeline(RenderPipeline pipeline, ShaderSource source, Executor executor) {
        return CompletableFuture.supplyAsync(() -> new PendingPipeline(pipeline, source), executor);
    }

    public final class PendingPipeline {
        private final RenderPipeline pipeline;
        private final ShaderSource source;

        private PendingPipeline(RenderPipeline pipeline, ShaderSource source) {
            this.pipeline = pipeline;
            this.source = source;
        }

        public CompiledRenderPipeline finishCompile() {
            var compiled = new CompiledRenderPipeline(pipeline, source);
            var previous = programs.put(pipeline, compiled);
            if (previous != null) previous.close();
            return compiled;
        }
    }

    @Override
    public void close() {
        programs.values().forEach(CompiledRenderPipeline::close);
        programs.clear();
    }
}
