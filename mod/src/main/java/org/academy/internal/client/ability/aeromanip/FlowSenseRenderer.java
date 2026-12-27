package org.academy.internal.client.ability.aeromanip;

import org.academy.api.client.render.gpu.*;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class FlowSenseRenderer implements AutoCloseable {
    private static final RenderPipeline PIPELINE = RenderPipeline.builder()
            .withLocation(AcademyCraft.academy("pipeline/flow_sense"))
            .withVertexShader(AcademyCraft.academy("core/flow_sense"))
            .withFragmentShader(AcademyCraft.academy("core/flow_sense"))
            .withBindGroupLayout(BindGroupLayout.builder().withUniform("FlowView", UniformType.UNIFORM_BUFFER).build())
            .withVertexBinding(0, VertexLayout.builder(0).addAttribute("UV0", GpuFormat.RG32_FLOAT).build())
            .withVertexBinding(1, VertexLayout.builder(1).addAttribute("Position", GpuFormat.RGB32_FLOAT)
                    .addAttribute("Color", GpuFormat.RGBA8_UNORM).addAttribute("MarkerSize", GpuFormat.R32_FLOAT).build())
            .withPrimitiveTopology(VertexFormat.Mode.QUADS).withCull(false)
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT)).build();
    private @Nullable ByteBuffer bytes;
    private @Nullable GpuBuffer quad;
    private @Nullable GpuBuffer vertices, uniform;
    private long lastNanos, prepareNanos, uploadNanos, frames;
    private int drawn;
    private @Nullable GpuQueryPool profile;
    private int profileSlots;

    public void beginGpuProfile() {
        if (profile != null) profile.close();
        profile = Graphics.getDevice().createTimestampQueryPool(256); profileSlots = 0;
    }
    public List<Long> gpuSamples() {
        var samples = new ArrayList<Long>();
        if (profile == null) return samples;
        double period = Graphics.getDevice().getDeviceInfo().timestampPeriod();
        for (int i = 0; i < profileSlots; i += 2) {
            var start = profile.getValue(i); var end = profile.getValue(i + 1);
            if (start.isPresent() && end.isPresent()) samples.add((long) ((end.getAsLong() - start.getAsLong()) * period));
        }
        return samples;
    }
    public long lastNanos() { return lastNanos; }
    public long prepareNanos() { return prepareNanos; }
    public long uploadNanos() { return uploadNanos; }
    public long frames() { return frames; }
    public int drawn() { return drawn; }
    public void render(FlowObservationCache cache, long tick, Vec3 camera, Matrix4fc view, Matrix4fc projection) {
        long start = System.nanoTime();
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        try {
            int capacity = FlowObservationCache.MAX_MARKERS * 20;
            if (bytes == null) bytes = MemoryUtil.memAlloc(capacity);
            if (vertices == null) {
                vertices = Graphics.getDevice().createBuffer(() -> "Flow markers", GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_MAP_WRITE, capacity);
            }
            if (uniform == null) {
                uniform = Graphics.getDevice().createBuffer(() -> "Flow view", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, 80);
            }
            if (quad == null) {
                try (var stack = MemoryStack.stackPush()) {
                    var corners = stack.malloc(32);
                    corners.putFloat(-1).putFloat(-1).putFloat(1).putFloat(-1)
                            .putFloat(1).putFloat(1).putFloat(-1).putFloat(1).flip();
                    quad = Graphics.getDevice().createBuffer(() -> "Flow quad", GpuBuffer.USAGE_VERTEX, corners);
                }
            }
        } catch (RuntimeException | Error failure) {
            releaseBuffers();
            throw failure;
        }
        bytes.clear(); drawn = 0;
        float partial = mc.getTimer().getGameTimeDeltaPartialTick(false);
        var matrix = new Matrix4f(projection).mul(view);
        var clip = new Vector4f();
        for (var marker : cache.markers()) {
            if (marker.expiresAt <= tick) continue;
            var entity = mc.level.getEntity(marker.sample.id());
            double x, y, z;
            if (entity != null) {

                if (!entity.getUUID().equals(marker.sample.uuid()) || entity.isRemoved()) continue;
                if (entity.distanceToSqr(mc.player) > cache.range() * cache.range()) continue;
                var position = entity.getPosition(partial);
                x = position.x - camera.x; y = position.y + entity.getBbHeight() * .5 - camera.y; z = position.z - camera.z;
            } else {
                var position = marker.position(tick + partial);
                if (position.distanceToSqr(mc.player.position()) > (cache.range() + 2) * (cache.range() + 2)) continue;
                x = position.x - camera.x; y = position.y - camera.y; z = position.z - camera.z;
            }
            clip.set((float) x, (float) y, (float) z, 1).mul(matrix);
            if (clip.w <= 0 || Math.abs(clip.x) > clip.w * 1.05f || Math.abs(clip.y) > clip.w * 1.05f) continue;
            float size = (float) Math.clamp(240 * marker.sample.width() / Math.max(1, Math.sqrt(x * x + y * y + z * z)), 5, 18);
            float alpha = (float) Math.min(.68, Math.min((tick + partial - marker.bornAt) / 4,
                    (marker.expiresAt - tick - partial) / 8));
            bytes.putFloat((float) x).putFloat((float) y).putFloat((float) z);
            bytes.put((byte) 190).put((byte) 229).put((byte) 235).put((byte) Math.round(Math.clamp(alpha, 0, 1) * 255));
            bytes.putFloat(size);
            drawn++;
        }
        prepareNanos = System.nanoTime() - start;
        if (drawn == 0) { lastNanos = prepareNanos; uploadNanos = 0; return; }
        bytes.flip();
        var encoder = Graphics.getDevice().createCommandEncoder();
        var instanceSlice = vertices.slice(0, bytes.remaining());
        try (var mapped = instanceSlice.map(false, true)) { mapped.data().put(bytes); }
        var uniformSlice = uniform.slice();
        var main = mc.getMainRenderTarget();
        try (var stack = MemoryStack.stackPush()) {
            var data = Std140Builder.onStack(stack, 80);
            data.putMat4f(matrix); data.putVec4(2f / main.width, 2f / main.height, 0, 0);
            try (var mapped = uniformSlice.map(false, true)) { mapped.data().put(data.get()); }
        }
        uploadNanos = System.nanoTime() - start - prepareNanos;
        var indices = Graphics.getSequentialBuffer(VertexFormat.Mode.QUADS);
        var indexBuffer = indices.getBuffer(6);
        boolean sampleGpu = profile != null && profileSlots < 256;
        if (sampleGpu) encoder.writeTimestamp(profile, profileSlots++);
        try (var pass = encoder.createRenderPass(() -> "Flow sense markers", Graphics.colorView(main), Optional.empty())) {
            pass.setPipeline(Graphics.getCompiledPipeline(PIPELINE)); pass.setUniform("FlowView", uniformSlice);
            pass.setVertexBuffer(0, quad.slice()); pass.setVertexBuffer(1, instanceSlice);
            pass.setIndexBuffer(indexBuffer, indices.type());
            pass.drawIndexed(6, drawn, 0, 0, 0);
        }
        if (sampleGpu) encoder.writeTimestamp(profile, profileSlots++);
        frames++; lastNanos = System.nanoTime() - start;
    }

    private void releaseBuffers() {
        if (bytes != null) MemoryUtil.memFree(bytes);
        bytes = null;
        if (vertices != null) vertices.close();
        if (quad != null) quad.close();
        if (uniform != null) uniform.close();
        vertices = uniform = null;
        quad = null;
    }

    @Override public void close() {
        releaseBuffers();
        if (profile != null) profile.close();
        profile = null; profileSlots = 0;
    }
}
