package org.academy.api.client.render.vfxgraph.sim;

import org.academy.api.client.render.graph.type.Curve;
import org.academy.api.client.render.graph.type.Gradient;
import org.academy.api.client.render.graph.type.Value;
import org.academy.api.client.render.graph.type.ValueType;
import org.academy.api.client.render.vfxgraph.arc.ArcBuffer;
import org.academy.api.client.render.vfxgraph.arc.EffectArcSource;
import org.academy.api.client.render.vfxgraph.shape.SurfaceProjector;
import org.academy.api.client.render.vfxgraph.shape.SurfaceSampler;
import org.academy.api.client.render.vfxgraph.shape.SurfaceOcclusionSampler;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.IntConsumer;

/**
 * 模拟帧上下文：dt、累计时间、随机源、黑板曲线/渐变、存活参数、本帧 spawn 批次、电弧缓冲。
 */
public final class SimContext {
    private final float dt;
    private final float time;
    private final Random random;
    private final Map<String, Curve> curves;
    private final Map<String, Gradient> gradients;
    private final Map<String, Value> liveParams;
    private final ArcBuffer arcs;
    private @Nullable CurveStripBuffer strips;

    public void setStrips(CurveStripBuffer strips) { this.strips = strips; }
    public CurveStripBuffer strips() {
        if (strips == null) strips = new CurveStripBuffer();
        return strips;
    }
    private Map<String, SurfaceProjector> surfaces = Map.of();
    private Map<String, EffectArcSource> arcSources = Map.of();

    public void setArcSources(Map<String, EffectArcSource> sources) {
        arcSources = sources;
    }

    public @Nullable EffectArcSource arcSource(String name) {
        return arcSources.get(name);
    }
    private Map<String, SurfaceSampler> samplers = Map.of();
    public void setSamplers(Map<String, SurfaceSampler> value) { samplers = value; }
    public @Nullable SurfaceSampler sampler(String name) { return samplers.get(name); }
    private Map<String, SurfaceOcclusionSampler> occlusionSamplers = Map.of();
    public void setOcclusionSamplers(Map<String, SurfaceOcclusionSampler> value) { occlusionSamplers = value; }
    public @Nullable SurfaceOcclusionSampler occlusionSampler(String name) { return occlusionSamplers.get(name); }

    public int spawnStart;

    public void setSurfaces(Map<String, SurfaceProjector> surfaces) {
        this.surfaces = surfaces;
    }

    public SurfaceProjector surface(String name) {
        return surfaces.getOrDefault(name, SurfaceProjector.IDENTITY);
    }
    private final List<SpawnBatch> emittedBatches = new ArrayList<>();
    private List<SpawnBatch> incomingBatches = List.of();

    public SimContext(float dt, float time, Random random) {
        this(dt, time, random, Map.of(), Map.of(), Map.of());
    }

    public SimContext(float dt, float time, Random random, Map<String, Curve> curves, Map<String, Gradient> gradients) {
        this(dt, time, random, curves, gradients, Map.of());
    }

    public SimContext(float dt, float time, Random random, Map<String, Curve> curves, Map<String, Gradient> gradients,
                      Map<String, Value> liveParams) {
        this(dt, time, random, curves, gradients, liveParams, new ArcBuffer());
    }

    public SimContext(float dt, float time, Random random, Map<String, Curve> curves, Map<String, Gradient> gradients,
                      Map<String, Value> liveParams, ArcBuffer arcs) {
        this.dt = dt;
        this.time = time;
        this.random = random;
        this.curves = curves;
        this.gradients = gradients;
        this.liveParams = liveParams;
        this.arcs = arcs;
        this.spawnStart = 0;
    }

    public float dt() {
        return dt;
    }

    public float time() {
        return time;
    }

    public Random random() {
        return random;
    }

    public ArcBuffer arcs() {
        return arcs;
    }

    public void emitBatch(int start, int end) {
        if (start != end) emittedBatches.add(new SpawnBatch(start, end));
    }

    void drainEmittedBatches(List<SpawnBatch> batches) {
        batches.clear();
        if (!emittedBatches.isEmpty()) {
            batches.addAll(emittedBatches);
            emittedBatches.clear();
        }
    }

    public List<SpawnBatch> emittedBatches() {
        return List.copyOf(emittedBatches);
    }

    public void clearEmittedBatches() {
        emittedBatches.clear();
    }

    public void setIncomingBatches(List<SpawnBatch> batches) {
        this.incomingBatches = List.copyOf(batches);
    }

    public List<SpawnBatch> incomingBatches() {
        return incomingBatches;
    }

    public boolean hasIncomingBatches() {
        return !incomingBatches.isEmpty();
    }

    public Map<String, Curve> curves() {
        return curves;
    }

    public Map<String, Gradient> gradients() {
        return gradients;
    }

    public Map<String, Value> liveParams() {
        return liveParams;
    }

    /**
     * 遍历本帧新粒子索引（由 incomingBatches 汇总）。
     */
    public void forEachIncoming(IntConsumer action) {
        for (var batch : incomingBatches) {
            for (var i = batch.start(); i < batch.end(); i++) {
                action.accept(i);
            }
        }
    }

    /**
     * 读取存活浮点参数（有绑定返回绑定值，无则返回默认）。
     */
    public float paramFloat(String paramId, float defaultVal) {
        if (paramId.isEmpty()) return defaultVal;
        var v = liveParams.get(paramId);
        return v != null && v.type() == ValueType.FLOAT ? v.asFloat() : defaultVal;
    }

    /**
     * 读取存活 Vec3 参数的单个分量（index 0/1/2 = x/y/z）。
     */
    public float paramVec3(String paramId, int index, float defaultVal) {
        if (paramId.isEmpty()) return defaultVal;
        var v = liveParams.get(paramId);
        if (v != null && v.type() == ValueType.VEC3) {
            var a = v.asVec3();
            return index == 0 ? a.x() : index == 1 ? a.y() : a.z();
        }
        return defaultVal;
    }

    /**
     * 读取存活颜色参数的单个分量（index 0/1/2/3 = r/g/b/a）。
     */
    public float paramColor(String paramId, int index, float defaultVal) {
        if (paramId.isEmpty()) return defaultVal;
        var v = liveParams.get(paramId);
        if (v != null && v.type() == ValueType.COLOR) {
            var a = v.asColor();
            return index == 0 ? a.x() : index == 1 ? a.y() : index == 2 ? a.z() : a.w();
        }
        return defaultVal;
    }

    /**
     * 获取黑板曲线。
     */
    public @Nullable Curve curve(String id) {
        return curves.get(id);
    }

    /**
     * 获取黑板渐变。
     */
    public @Nullable Gradient gradient(String id) {
        return gradients.get(id);
    }

    /**
     * 获取存活参数值。
     */
    public @Nullable Value param(String id) {
        return liveParams.get(id);
    }

    /**
     * 设置存活参数（如果不存在）。
     */
    public void paramIfAbsent(String id, Value value) {
        liveParams.putIfAbsent(id, value);
    }

    /**
     * 设置黑板曲线（如果不存在）。
     */
    public void curveIfAbsent(String id, Curve curve) {
        curves.putIfAbsent(id, curve);
    }

    /**
     * 设置黑板渐变（如果不存在）。
     */
    public void gradientIfAbsent(String id, Gradient gradient) {
        gradients.putIfAbsent(id, gradient);
    }
}
