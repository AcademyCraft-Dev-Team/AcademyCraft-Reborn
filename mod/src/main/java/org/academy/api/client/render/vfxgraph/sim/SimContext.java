package org.academy.api.client.render.vfxgraph.sim;

import org.academy.api.client.render.graph.type.Curve;
import org.academy.api.client.render.graph.type.Gradient;
import org.academy.api.client.render.graph.type.Value;
import org.academy.api.client.render.graph.type.ValueType;
import org.academy.api.client.render.vfxgraph.curve.CurveBuffer;
import org.academy.api.client.render.vfxgraph.curve.EffectCurveSource;
import org.academy.api.client.render.vfxgraph.shape.SurfaceOcclusionSampler;
import org.academy.api.client.render.vfxgraph.shape.SurfaceProjector;
import org.academy.api.client.render.vfxgraph.shape.SurfaceSampler;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.function.IntConsumer;

public final class SimContext {
    private final float dt;
    private final float time;
    private final Random random;
    private final Map<String, Curve> curves;
    private final Map<String, Gradient> gradients;
    private final Map<String, Value> liveParams;
    private final Set<String> overriddenParams;
    private final CurveBuffer arcs;
    private final List<SpawnBatch> emittedBatches = new ArrayList<>();
    public int spawnStart;
    private Map<String, SurfaceProjector> surfaces = Map.of();
    private Map<String, EffectCurveSource> arcSources = Map.of();
    private Map<String, SurfaceOcclusionSampler> occlusionSamplers = Map.of();
    private Map<String, SurfaceSampler> samplers = Map.of();
    private List<SpawnBatch> incomingBatches = List.of();

    public SimContext(float dt, float time, Random random) {
        this(dt, time, random, Map.of(), Map.of(), Map.of());
    }

    public SimContext(float dt, float time, Random random, Map<String, Curve> curves, Map<String, Gradient> gradients) {
        this(dt, time, random, curves, gradients, Map.of());
    }

    public SimContext(float dt, float time, Random random, Map<String, Curve> curves, Map<String, Gradient> gradients,
                      Map<String, Value> liveParams) {
        this(dt, time, random, curves, gradients, liveParams, new CurveBuffer());
    }

    public SimContext(float dt, float time, Random random, Map<String, Curve> curves, Map<String, Gradient> gradients,
                      Map<String, Value> liveParams, CurveBuffer arcs) {
        this(dt, time, random, curves, gradients, liveParams, new HashSet<>(), arcs);
    }

    public SimContext(float dt, float time, Random random, Map<String, Curve> curves, Map<String, Gradient> gradients,
                      Map<String, Value> liveParams, Set<String> overriddenParams, CurveBuffer arcs) {
        this.dt = dt;
        this.time = time;
        this.random = random;
        this.curves = curves;
        this.gradients = gradients;
        this.liveParams = liveParams;
        this.overriddenParams = overriddenParams;
        this.arcs = arcs;
        this.spawnStart = 0;
    }

    public void setArcSources(Map<String, EffectCurveSource> sources) {
        arcSources = sources;
    }

    public @Nullable EffectCurveSource arcSource(String name) {
        return arcSources.get(name);
    }

    void setOcclusionSamplers(Map<String, SurfaceOcclusionSampler> samplers) {
        occlusionSamplers = samplers;
    }

    public @Nullable SurfaceOcclusionSampler occlusionSampler(String name) {
        return occlusionSamplers.get(name);
    }

    public void setSamplers(Map<String, SurfaceSampler> value) {
        samplers = value;
    }

    public @Nullable SurfaceSampler sampler(String name) {
        return samplers.get(name);
    }

    public void setSurfaces(Map<String, SurfaceProjector> surfaces) {
        this.surfaces = surfaces;
    }

    public SurfaceProjector surface(String name) {
        return surfaces.getOrDefault(name, SurfaceProjector.IDENTITY);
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

    public CurveBuffer arcs() {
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

    public void forEachIncoming(IntConsumer action) {
        for (var batch : incomingBatches) {
            for (var i = batch.start(); i < batch.end(); i++) {
                action.accept(i);
            }
        }
    }

    public boolean isParamOverridden(String paramId) {
        return overriddenParams.contains(paramId);
    }

    public float paramFloat(String paramId, float defaultVal) {
        if (paramId.isEmpty()) return defaultVal;
        var v = liveParams.get(paramId);
        return v != null && v.type() == ValueType.FLOAT ? v.asFloat() : defaultVal;
    }

    public float paramVec3(String paramId, int index, float defaultVal) {
        if (paramId.isEmpty()) return defaultVal;
        var v = liveParams.get(paramId);
        if (v != null && v.type() == ValueType.VEC3) {
            var a = v.asVec3();
            return index == 0 ? a.x() : index == 1 ? a.y() : a.z();
        }
        return defaultVal;
    }

    public float paramColor(String paramId, int index, float defaultVal) {
        if (paramId.isEmpty()) return defaultVal;
        var v = liveParams.get(paramId);
        if (v != null && v.type() == ValueType.COLOR) {
            var a = v.asColor();
            return index == 0 ? a.x() : index == 1 ? a.y() : index == 2 ? a.z() : a.w();
        }
        return defaultVal;
    }

    public @Nullable Curve curve(String id) {
        return curves.get(id);
    }

    public @Nullable Gradient gradient(String id) {
        return gradients.get(id);
    }

    public @Nullable Value param(String id) {
        return liveParams.get(id);
    }

    public void paramIfAbsent(String id, Value value) {
        if (liveParams.containsKey(id)) return;
        liveParams.put(id, value);
        overriddenParams.add(id);
    }

    public void curveIfAbsent(String id, Curve curve) {
        curves.putIfAbsent(id, curve);
    }

    public void gradientIfAbsent(String id, Gradient gradient) {
        gradients.putIfAbsent(id, gradient);
    }
}
