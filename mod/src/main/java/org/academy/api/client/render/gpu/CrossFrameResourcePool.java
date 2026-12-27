package org.academy.api.client.render.gpu;

import com.mojang.blaze3d.pipeline.RenderTarget;

import java.util.ArrayDeque;
import java.util.Deque;

public final class CrossFrameResourcePool implements AutoCloseable {
    private final Deque<Entry> entries = new ArrayDeque<>();
    private final int maxAge;
    private int frame;

    private record Entry(RenderTargetDescriptor descriptor, RenderTarget target, int frame) {}

    public CrossFrameResourcePool(int maxAge) {
        this.maxAge = maxAge;
    }

    public RenderTarget acquire(RenderTargetDescriptor descriptor) {
        var iterator = entries.iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (entry.descriptor.equals(descriptor)) {
                iterator.remove();
                prepare(entry.target, descriptor);
                return entry.target;
            }
        }
        var target = Graphics.target("Pooled texture", descriptor.width(), descriptor.height(),
                descriptor.color().format(), descriptor.depth() == null ? null : descriptor.depth().format());
        prepare(target, descriptor);
        return target;
    }

    private void prepare(RenderTarget target, RenderTargetDescriptor descriptor) {
        var commands = Graphics.getDevice().createCommandEncoder();
        var color = Graphics.colorTexture(target);
        if (descriptor.depth() != null) {
            commands.clearColorAndDepthTextures(color, descriptor.color().clear(), Graphics.depthTexture(target), 1.0);
        } else {
            commands.clearColorTexture(color, descriptor.color().clear());
        }
    }

    public void release(RenderTargetDescriptor descriptor, RenderTarget target) {
        entries.addLast(new Entry(descriptor, target, frame));
    }

    public void endFrame() {
        frame++;
        while (!entries.isEmpty() && frame - entries.getFirst().frame() > maxAge) {
            entries.removeFirst().target.destroyBuffers();
        }
    }

    public void clear() {
        entries.forEach(entry -> entry.target.destroyBuffers());
        entries.clear();
    }

    @Override
    public void close() {
        clear();
    }
}
