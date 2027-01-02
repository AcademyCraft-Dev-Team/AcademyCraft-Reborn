package org.academy.api.client.render.vfxgraph.runtime;

import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.world.entity.Entity;
import org.academy.internal.client.time.TemporalEntityPresentation;
import org.academy.api.client.render.graph.model.Graph;
import org.academy.api.client.render.graph.type.Value;
import org.academy.api.client.render.vfxgraph.GraphEffect;
import org.academy.api.client.render.vfxgraph.arc.EffectArcSource;
import org.academy.api.client.render.vfxgraph.model.VfxSystem;
import org.academy.api.client.render.vfxgraph.nodes.VfxBlockRegistry;
import org.academy.api.client.render.vfxgraph.nodes.VfxNodeRegistry;
import org.academy.api.client.render.vfxgraph.operator.VfxOperatorRegistry;
import org.academy.api.client.render.vfxgraph.render.GraphCamera;
import org.academy.api.client.render.vfxgraph.render.RenderSpec;
import org.academy.api.client.render.vfxgraph.render.VfxGraphRenderer;
import org.academy.api.client.render.vfxgraph.render.WorldTransform;
import org.academy.api.client.render.vfxgraph.shape.SurfaceProjector;
import org.academy.api.client.render.vfxgraph.shape.SurfaceSampler;
import org.academy.api.client.render.vfxgraph.shape.SurfaceOcclusionSampler;
import org.joml.Quaternionf;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * 运行时 VFX 图效果实例（M15-03）：包装 [GraphEffect] + 世界变换 + 实体跟随 + 参数绑定 + 生命周期。
 *
 * <p>粒子在发射器局部坐标模拟，渲染时叠加 [WorldTransform]（位置/朝向/缩放）映射到世界。
 * 绑定经 [bind] 注入存活参数（M15-04），逐 tick 采样 Supplier，不重建模拟器。
 * M27 支持容器模型构造（[VfxSystem] → [VfxSystemSimulator]）。</p>
 */
public final class ActiveEffect {
    private final String assetKey;
    private final VfxNodeRegistry registry;
    private final @Nullable VfxBlockRegistry blockRegistry;
    private final @Nullable VfxOperatorRegistry operatorRegistry;
    private final Vector3f position = new Vector3f();
    private final Quaternionf rotation = new Quaternionf();
    private final Map<String, Supplier<Value>> bindings = new LinkedHashMap<>();
    private final Map<String, SurfaceProjector> surfaces = new LinkedHashMap<>();
    private final Map<String, EffectArcSource> arcSources = new LinkedHashMap<>();

    /** Bind procedural local paths without rebuilding the graph or allocating an effect per stroke. */
    public void bindArcs(String name, EffectArcSource source) {
        arcSources.put(name, Objects.requireNonNull(source));
        effect.setArcSource(name, source);
    }
    private final Map<String, SurfaceSampler> samplers = new LinkedHashMap<>();
    private final Map<String, SurfaceOcclusionSampler> occlusionSamplers = new LinkedHashMap<>();

    /** Binds a cached entity-neutral surface boundary query; preserved through asset reloads. */
    public void bindOcclusionSampler(String name, SurfaceOcclusionSampler sampler) {
        occlusionSamplers.put(name, Objects.requireNonNull(sampler));
        effect.setSurfaceOcclusionSampler(name, sampler);
    }

    /** A posed surface, including normals; retained through editor reload and simulation reset. */
    public void bindSurfaceSampler(String name, SurfaceSampler sampler) {
        samplers.put(name, Objects.requireNonNull(sampler));
        effect.setSurfaceSampler(name, sampler);
    }

    private GraphEffect effect;
    private @Nullable EffectFrameBinding frameBinding;
    private @Nullable EffectAnchor anchor;
    private final Matrix4f anchorTransform = new Matrix4f();
    private final Vector3f anchorScale = new Vector3f();
    private float gameAgeSeconds;
    private float gameLifetimeSeconds = Float.POSITIVE_INFINITY;
    private String refreshKey = "";

    public String refreshKey() { return refreshKey; }

    /** Renew an analytic pulse without rebuilding its simulator or pooled arc buffers. */
    public void refresh(String key) {
        refreshKey = Objects.requireNonNull(key);
        gameAgeSeconds = 0;
        hiddenElapsed = 0;
        bindings.clear();
        effect.resetLiveParams();
        followEntity = null;
        clockEntity = null;
        anchor = null;
        lastEntityAge = Double.NaN;
        replaySubject = null;
        frameBinding = null;
        cullingRadius = -1;
        renderDistance = -1;
        minimumFarPlane = 0;
        alwaysVisible = false;
        frameVisible = true;
        renderVisible = false;
        ignoreSceneDepth = false;
        scale = 1;
        rotation.identity();
        expiresAtNanos = Long.MAX_VALUE;
        gameLifetimeSeconds = Float.POSITIVE_INFINITY;
    }

    public void bindFrame(EffectFrameBinding binding) {
        frameBinding = Objects.requireNonNull(binding);
    }

    /** A reusable shape attachment, sampled before the optional per-frame parameter binding. */
    public void bindAnchor(EffectAnchor anchor) {
        this.anchor = Objects.requireNonNull(anchor);
    }

    /** A uniformly scaled attachment matrix, e.g. a hand, bone, camera, or non-player emitter. */
    public void setTransform(Matrix4fc transform) {
        transform.getTranslation(position);
        transform.getUnnormalizedRotation(rotation).normalize();
        scale = transform.getScale(anchorScale).x;
    }

    public void setGameTimeLifetimeSeconds(float seconds) {
        gameLifetimeSeconds = Float.isFinite(seconds) && seconds > 0 ? seconds : Float.POSITIVE_INFINITY;
    }

    public float gameAgeSeconds() { return gameAgeSeconds; }

    /** Advance the presentation age with the attached actor's rendered animation. */
    public void bindEntityClock(Entity entity) {
        clockEntity = Objects.requireNonNull(entity);
        lastEntityAge = Double.NaN;
    }

    /** Associate a custom anchor with its actor without changing the graph's clock or transform. */
    public void bindReplaySubject(@Nullable Entity entity) {
        replaySubject = entity;
    }

    @Nullable Entity replaySubject() {
        return replaySubject != null ? replaySubject : clockEntity != null ? clockEntity : followEntity;
    }

    void hideDuringReplay() {
        renderVisible = false;
        lastEntityAge = Double.NaN;
        hiddenElapsed = 0;
    }

    /** The presentation clock advances even when the effect is offscreen, and freezes on pause. */
    public void bindGameTime(String parameter) {
        bind(parameter, () -> Value.of(gameAgeSeconds));
    }

    boolean updateFrame(float dt, @Nullable GraphCamera camera, float partialTick) {
        if (stopped) return true;
        if (clockEntity != null && camera != null) {
            double age = TemporalEntityPresentation.sampleAge(clockEntity, partialTick);
            if (!Double.isNaN(lastEntityAge) && dt > 0) {
                gameAgeSeconds += (float) (Math.max(0, age - lastEntityAge) / 20.0);
                lastEntityAge = Math.max(lastEntityAge, age);
            } else {
                lastEntityAge = age;
            }
        } else if (Float.isFinite(dt) && dt > 0) {
            gameAgeSeconds += dt;
        }
        if (updateState()) return true;
        if (followEntity != null && camera != null) {
            var sampled = TemporalEntityPresentation.samplePosition(followEntity, partialTick);
            position.set((float) sampled.x, (float) sampled.y, (float) sampled.z);
        }
        if (anchor != null) {
            anchorTransform.identity();
            if (!anchor.sample(anchorTransform, partialTick)) {
                stop();
                return true;
            }
            setTransform(anchorTransform);
        }
        if (frameBinding != null && camera != null && !frameBinding.update(this, camera, partialTick)) {
            stop();
            return true;
        }
        return stopped;
    }

    /** Bind a local projection surface; preserved through asset reloads, independent of player entities. */
    public void bindSurface(String name, SurfaceProjector surface) {
        surfaces.put(name, Objects.requireNonNull(surface));
        effect.setSurfaceProjector(name, surface);
    }
    private float scale = 1f;
    private float minimumFarPlane;
    private long expiresAtNanos = Long.MAX_VALUE;
    private boolean alwaysVisible;
    private boolean frameVisible = true;
    private boolean renderVisible;
    private final Vector3f cullingCenter = new Vector3f();
    private float cullingRadius = -1f;
    private float renderDistance = -1f;
    private float hiddenElapsed;

    /** Explicit conservative world-space bounds, independent of the graph emitter origin. */
    public void setCullingSphere(Vector3f center, float radius) {
        if (!Float.isFinite(radius) || radius < 0 || !center.isFinite()) {
            throw new IllegalArgumentException("Invalid VFX bounds");
        }
        cullingCenter.set(center);
        cullingRadius = radius;
    }

    public Vector3f cullingCenter() { return cullingRadius >= 0 ? cullingCenter : position; }
    public float cullingRadius(float fallback) {
        float radius = cullingRadius >= 0 ? cullingRadius : fallback;
        float stripRadius = effect.curveStripRadius() * Math.abs(scale);
        if (stripRadius > 0 && cullingRadius >= 0) stripRadius += position.distance(cullingCenter);
        return Math.max(radius, stripRadius);
    }
    public void setRenderDistance(float distance) { renderDistance = Math.max(0f, distance); }
    public float renderDistance(float fallback) { return renderDistance >= 0 ? renderDistance : fallback; }
    /** During a frame binding this is the previous frame's result; rendering publishes the new result. */
    public boolean renderVisible() { return renderVisible; }
    void setRenderVisible(boolean visible) { renderVisible = visible; }

    /** Coarse offscreen simulation preserves aging without per-frame particle/arc work. */
    float simulationStep(float dt, boolean visible) {
        hiddenElapsed += dt;
        if (!visible && hiddenElapsed < 0.2f) return 0f;
        float step = hiddenElapsed;
        hiddenElapsed = 0f;
        return step;
    }
    private @Nullable Entity followEntity;
    private @Nullable Entity clockEntity;
    private @Nullable Entity replaySubject;
    private double lastEntityAge = Double.NaN;
    /** Skip soft-particle scene depth (use far plane). See {@link WorldTransform#ignoreSceneDepth()}. */
    private boolean ignoreSceneDepth;
    private boolean stopped;

    ActiveEffect(String assetKey, Graph graph, VfxNodeRegistry registry, Vector3f position) {
        this.assetKey = assetKey;
        this.registry = registry;
        this.blockRegistry = null;
        this.operatorRegistry = null;
        this.position.set(position);
        this.effect = new GraphEffect(graph, registry);
    }

    /**
     * 容器模型构造（M27）：VfxSystem → GraphEffect.container（批次 flow + 数据流算子）。
     */
    ActiveEffect(String assetKey, VfxSystem system, VfxNodeRegistry registry,
                 VfxBlockRegistry blockRegistry, VfxOperatorRegistry operatorRegistry, Vector3f position) {
        this.assetKey = assetKey;
        this.registry = registry;
        this.blockRegistry = blockRegistry;
        this.operatorRegistry = operatorRegistry;
        this.position.set(position);
        this.effect = GraphEffect.container(system, blockRegistry, operatorRegistry, system.parameters());
    }

    ActiveEffect(String assetKey, GraphEffect effect, VfxNodeRegistry registry,
                 VfxBlockRegistry blockRegistry, VfxOperatorRegistry operatorRegistry, Vector3f position) {
        this.assetKey = assetKey;
        this.registry = registry;
        this.blockRegistry = blockRegistry;
        this.operatorRegistry = operatorRegistry;
        this.position.set(position);
        this.effect = effect;
    }

    public String assetKey() {
        return assetKey;
    }

    public GraphEffect effect() {
        return effect;
    }

    public RenderSpec spec() {
        return effect.spec();
    }

    /**
     * 全部输出规格（M21n 多输出，供渲染器池/glow 判定）。
     */
    public List<RenderSpec> specs() {
        return effect.specs();
    }

    public Vector3f position() {
        return position;
    }

    public Quaternionf rotation() {
        return rotation;
    }

    public float scale() {
        return scale;
    }

    public void setPosition(Vector3f position) {
        this.position.set(position);
    }

    public void setRotation(Quaternionf rotation) {
        this.rotation.set(rotation);
    }

    public void setScale(float scale) {
        this.scale = scale;
    }

    /**
     * 为一次性效果设置真实时间寿命。使用单调时钟而不是累计模拟步长，避免管理器的
     * tick 与逐帧模拟同时推进时把寿命重复扣除。
     */
    public void setLifetimeSeconds(float lifetimeSeconds) {
        if (!Float.isFinite(lifetimeSeconds) || lifetimeSeconds <= 0f) {
            expiresAtNanos = Long.MAX_VALUE;
            return;
        }
        var durationNanos = (long) (lifetimeSeconds * 1_000_000_000L);
        expiresAtNanos = System.nanoTime() + Math.max(1L, durationNanos);
    }

    /**
     * 跳过管理器的距离与视锥剔除。适用于范围远大于发射器包围球、或本身输出屏幕空间画面的效果。
     */
    public void setAlwaysVisible(boolean alwaysVisible) {
        this.alwaysVisible = alwaysVisible;
    }

    /** External analytic effects may cull before simulation without freezing their presentation clock. */
    public void setFrameVisible(boolean visible) { frameVisible = visible; }
    public boolean frameVisible() { return frameVisible; }
    public boolean isExpired() {
        return stopped || System.nanoTime() >= expiresAtNanos || gameAgeSeconds >= gameLifetimeSeconds;
    }

    public boolean alwaysVisible() {
        return alwaysVisible;
    }

    /**
     * Skip soft-particle scene-depth sampling so billboards stay visible against water /
     * nearby geometry that would otherwise drive depthDiff &lt; 0 and zero alpha.
     */
    public void setIgnoreSceneDepth(boolean ignoreSceneDepth) {
        this.ignoreSceneDepth = ignoreSceneDepth;
    }

    public boolean ignoreSceneDepth() {
        return ignoreSceneDepth;
    }

    /**
     * 为超大世界空间效果提供独立的最小远裁剪面，不受客户端区块视距降低影响。
     */
    public void setMinimumFarPlane(float minimumFarPlane) {
        this.minimumFarPlane = Math.max(0f, minimumFarPlane);
    }

    public float minimumFarPlane() { return minimumFarPlane; }

    GraphCamera cameraForRendering(GraphCamera camera) {
        return minimumFarPlane > 0f ? camera.withMinimumFarPlane(minimumFarPlane) : camera;
    }

    /** 跟随实体：每 tick 把发射器原点对齐实体位置。 */
    public void follow(@Nullable Entity entity) {
        this.followEntity = entity;
        if (entity != null) {
            this.position.set((float) entity.getX(), (float) entity.getY(), (float) entity.getZ());
        }
    }

    /**
     * 绑定存活参数：每次 tick 采样 supplier 写入图参数（不重建模拟器，M15-04）。
     */
    public void bind(String parameterId, Supplier<Value> supplier) {
        bindings.put(parameterId, supplier);
    }

    public void stop() {
        if (stopped) return;
        stopped = true;
        renderVisible = false;
        followEntity = null;
        clockEntity = null;
        anchor = null;
        replaySubject = null;
        frameBinding = null;
        bindings.clear();
        surfaces.clear();
        samplers.clear();
        occlusionSamplers.clear();
        arcSources.clear();
        effect.close();
    }

    public boolean isStopped() {
        return stopped;
    }

    public boolean tick(float dt) {
        if (updateFrame(dt, null, 0)) return true;
        simulate(dt);
        return false;
    }

    void simulate(float dt) {
        if (dt > 0f) effect.tick(dt);
    }

    boolean updateState() {
        if (isExpired()) {
            stop();
            return true;
        }
        if (followEntity != null) {
            if (followEntity.isRemoved()) {
                stop();
                return true;
            }
            position.set((float) followEntity.getX(), (float) followEntity.getY(), (float) followEntity.getZ());
        }
        for (var entry : bindings.entrySet()) {
            var value = entry.getValue().get();
            if (stopped) return true;
            effect.setLiveParam(entry.getKey(), value);
        }
        return false;
    }

    public WorldTransform worldTransform() {
        return new WorldTransform(position, rotation, scale, ignoreSceneDepth);
    }

    public void render(GpuTextureView target, @Nullable GpuTextureView depth,
                       GraphCamera camera, VfxGraphRenderer renderer, boolean clear) {
        render(target, depth, camera, renderer, clear, false);
    }

    public void render(GpuTextureView target, @Nullable GpuTextureView depth,
                       GraphCamera camera, VfxGraphRenderer renderer, boolean clear, boolean bloomPass) {
        effect.render(target, depth, camera, renderer, clear, worldTransform(), bloomPass);
    }

    void reload(Graph graph) {
        replace(prepare(new GraphEffect(graph, registry))).close();
    }

    void reload(VfxSystem system) {
        replace(prepare(GraphEffect.container(system, blockRegistry, operatorRegistry, system.parameters()))).close();
    }

    GraphEffect prepare(GraphEffect next) {
        surfaces.forEach(next::setSurfaceProjector);
        samplers.forEach(next::setSurfaceSampler);
        occlusionSamplers.forEach(next::setSurfaceOcclusionSampler);
        arcSources.forEach(next::setArcSource);
        for (var key : bindings.keySet()) {
            var value = effect.liveParam(key);
            if (value != null) next.setLiveParam(key, value);
        }
        return next;
    }

    GraphEffect replace(GraphEffect next) {
        var old = effect;
        effect = next;
        return old;
    }
}
