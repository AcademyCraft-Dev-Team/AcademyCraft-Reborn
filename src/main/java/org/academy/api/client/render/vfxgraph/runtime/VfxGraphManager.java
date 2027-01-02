package org.academy.api.client.render.vfxgraph.runtime;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import org.academy.AcademyCraft;
import org.academy.api.client.render.vfxgraph.GraphEffect;
import org.academy.api.client.render.graph.model.Graph;
import org.academy.api.client.render.graph.registry.SimpleNodeRegistry;
import org.academy.api.client.render.graph.serialize.JsonGraphCodec;
import org.academy.api.client.render.vfxgraph.model.VfxContextType;
import org.academy.api.client.render.vfxgraph.nodes.VfxBlockRegistry;
import org.academy.api.client.render.vfxgraph.nodes.VfxBlocks;
import org.academy.api.client.render.vfxgraph.nodes.VfxNodeRegistry;
import org.academy.api.client.render.vfxgraph.nodes.VfxNodes;
import org.academy.api.client.render.vfxgraph.operator.VfxOperatorRegistry;
import org.academy.api.client.render.vfxgraph.operator.VfxOperators;
import org.academy.api.client.render.vfxgraph.render.GraphCamera;
import org.academy.api.client.render.vfxgraph.render.VfxGraphRenderer;
import org.academy.api.client.render.vfxgraph.serialize.JsonVfxGraphCodec;
import org.academy.api.client.render.vfxgraph.serialize.VfxGraphSchemaVersion;
import org.academy.internal.client.render.vfx.TemporalGraphFrame;
import org.academy.internal.client.time.TemporalEffectHistory;
import org.academy.internal.client.time.TemporalReplayClient;
import org.academy.internal.client.time.TemporalReplayClient.Track;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Supplier;

public final class VfxGraphManager {
    private static final Logger LOGGER = AcademyCraft.getLogger();
    public static final VfxGraphManager INSTANCE = new VfxGraphManager();

    private final SimpleNodeRegistry metadata = new SimpleNodeRegistry();
    private final VfxNodeRegistry vfxRegistry = new VfxNodeRegistry();
    private final VfxBlockRegistry blockRegistry = new VfxBlockRegistry();
    private final VfxOperatorRegistry operatorRegistry = new VfxOperatorRegistry();
    private final Set<String> deleted = new HashSet<>();
    private Map<String, Definition> definitions = Map.of();
    private boolean packLoaded;
    private final EffectBudget budget = new EffectBudget();
    private final Set<ActiveEffect> effects = new LinkedHashSet<>();
    private final List<TemporalGraphFrame> replayGlow = new ArrayList<>();
    private @Nullable VfxGraphRenderer worldRenderer;
    private @Nullable GraphFileWatcher fileWatcher;
    private boolean initialized;
    private long lastRenderNanos = -1;
    /**
     * 最近一帧的相机（供 glow pass 复用，与主渲染同帧）。
     */
    private @Nullable GraphCamera lastCamera;

    private VfxGraphManager() {
        VfxNodes.registerAll(metadata, vfxRegistry);
        VfxBlocks.registerAll(metadata, blockRegistry);
        VfxOperators.registerAll(metadata, operatorRegistry);
    }

    static float frameDelta(long previous, long now, boolean paused) {
        if (paused) return 0;
        return previous <= 0 ? 1f / 60f : Math.clamp((now - previous) / 1e9f, 0, 0.1f);
    }

    static float scaledDelta(float elapsed, float rate) {
        return Float.isFinite(elapsed) && elapsed > 0 && Float.isFinite(rate) && rate > 0
                ? Math.min(elapsed * rate, 2f) : 0;
    }

    private static String normalizedKey(Identifier assetId) {
        var s = assetId.toString();
        return s.endsWith(".json") ? s.substring(0, s.length() - 5) : s;
    }

    public Optional<Graph> flatAsset(Identifier assetId) {
        var definition = definitions.get(normalizedKey(assetId));
        return definition == null ? Optional.empty() : definition.flat();
    }

    public VfxNodeRegistry vfxRegistry() {
        return vfxRegistry;
    }

    public EffectBudget budget() {
        return budget;
    }

    public boolean isInitialized() {
        return initialized;
    }

    /**
     * 由 {@code AcademyCraftClient.initRender()} 调用。
     */
    public void init() {
        initialized = true;
    }

    /**
     * 由 {@code AcademyCraftClient.onClientStopped()} 调用。
     */
    public void close() {
        initialized = false;
        var failures = new VfxCleanup();
        failures.attempt(this::stopFileWatcher);
        failures.attempt(this::clearEffects);
        invalidateAll();
        if (worldRenderer != null) failures.attempt(worldRenderer::close);
        worldRenderer = null;
        failures.finish();
    }

    public void startFileWatcher(Path root) {
        if (fileWatcher != null) {
            return;
        }
        try {
            var watcher = new GraphFileWatcher(root);
            try {
                watcher.registerTree();
                watcher.startLoop();
                fileWatcher = watcher;
            } finally {
                if (fileWatcher != watcher) watcher.close();
            }
        } catch (IOException exception) {
            LOGGER.warn("Unable to start vfx graph file watcher at {}", root, exception);
        }
    }

    public void stopFileWatcher() {
        if (fileWatcher != null) {
            fileWatcher.close();
            fileWatcher = null;
        }
    }

    /**
     * 逐 effect tick。移除已停止或跟随实体已移除的效果。
     * Explicit simulation for tools/tests. In-game frame simulation is owned by renderFrame.
     */
    public void tick(float dt) {
        tick(dt, 1);
    }

    public void tick(float elapsed, float rate) {
        if (!initialized) return;
        float dt = scaledDelta(elapsed, rate);
        for (var effect : activeEffects()) {
            try {
                effect.effect().setSpawnLimit(budget.maxParticlesPerEffect());
                if (effect.updateFrame(dt, lastCamera, 0)) effects.remove(effect);
                else effect.simulate(dt);
            } catch (RuntimeException failure) {
                discard(effect, "tick", failure);
            }
        }
    }

    private void discard(ActiveEffect effect, String stage, RuntimeException failure) {
        effects.remove(effect);
        try {
            effect.stop();
        } catch (RuntimeException cleanup) {
            if (failure != cleanup) failure.addSuppressed(cleanup);
        }
        LOGGER.error("VFX {} [{}] failed during {}", effect.assetKey(), effect.refreshKey(), stage, failure);
    }

    public record FrameStatistics(int active, int visible, int culled, int simulated) {}
    private FrameStatistics frameStatistics = new FrameStatistics(0, 0, 0, 0);
    private int replayedEffectCount;
    private final Map<Float, GraphCamera> frameCameras = new HashMap<>();
    public FrameStatistics frameStatistics() { return frameStatistics; }
    /** Historical graphs submitted to the last main pass, independent of the live effect count. */
    public int replayedEffectCount() { return replayedEffectCount; }

    private VfxGraphRenderer renderer() {
        if (worldRenderer == null) worldRenderer = new VfxGraphRenderer();
        return worldRenderer;
    }

    public VfxGraphRenderer.InstancingStatistics instancingStatistics() {
        return worldRenderer == null ? new VfxGraphRenderer.InstancingStatistics(0, 0, 0, 0, 0)
                : worldRenderer.instancingStatistics();
    }

    /** Cull before simulation, vertex building, staging and draw submission. */
    public void renderFrame(GpuTextureView target, @Nullable GpuTextureView depth, GraphCamera camera) {
        if (!initialized) return;
        lastCamera = camera;
        frameCameras.clear();
        boolean paused = Minecraft.getInstance().isPaused();
        long now = System.nanoTime();
        float dt = frameDelta(lastRenderNanos, now, paused);
        lastRenderNanos = now;
        float partialTick = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
        int visible = 0, culled = 0, simulated = 0;
        budget.beginCurveStripFrame();
        replayGlow.clear();
        replayedEffectCount = 0;
        boolean temporal = TemporalReplayClient.active();
        if (temporal) TemporalEffectHistory.beginGraphs();
        for (var effect : activeEffects()) {
            GraphCamera effectCamera;
            try {
                effect.effect().setSpawnLimit(budget.maxParticlesPerEffect());
                var track = temporal ? replayTrack(effect) : null;
                if (track != null && track.playing()) {
                    effect.hideDuringReplay();
                    if (effect.isExpired()) {
                        effect.stop();
                        effects.remove(effect);
                    }
                    continue;
                }
                if (effect.updateFrame(dt, camera, partialTick)) { effects.remove(effect); continue; }
                if (temporal) {
                    track = replayTrack(effect);
                    if (track != null && track.playing()) {
                        effect.hideDuringReplay();
                        continue;
                    }
                }
                effectCamera = frameCameras.computeIfAbsent(effect.minimumFarPlane(),
                        far -> camera.withMinimumFarPlane(far));
                float radius = effect.cullingRadius(budget.effectRadius());
                boolean draw = effect.frameVisible() && (effect.alwaysVisible()
                        || (budget.shouldRender(effectCamera.position(), effect.cullingCenter(), radius,
                                effect.renderDistance(budget.maxRenderDistance()))
                        && budget.sphereInFrustum(effectCamera.projection(), effectCamera.viewRotation(),
                                effectCamera.position(), effect.cullingCenter(), radius)));
                // Analytic callers using frameVisible manage their own presentation clock.
                if (dt > 0 && effect.frameVisible()) {
                    effect.effect().setCurveStripPointBudget(budget.maxCurveStripPointsPerEffect());
                    float step = effect.simulationStep(dt, draw);
                    if (step > 0f) { effect.simulate(step); simulated++; }
                }
                if (draw && !budget.tryReserveCurveStripVertices(effect.effect().curveStripFrameVertexCount())) draw = false;
                effect.setRenderVisible(draw);
                if (track != null && effect.frameVisible()) {
                    TemporalEffectHistory.captureGraph(track, effect.replaySubject(), effect, budget);
                }
                if (!draw) { culled++; continue; }
            } catch (RuntimeException failure) {
                discard(effect, "frame", failure);
                continue;
            }
            visible++;
            var renderer = renderer();
            effect.render(target, depth, effectCamera, renderer, false, false);
        }
        if (temporal) {
            TemporalEffectHistory.replayGraphs(partialTick, frame -> {
                var effectCamera = frameCameras.computeIfAbsent(frame.farPlane(), camera::withMinimumFarPlane);
                if (!frame.visible(effectCamera, budget)) return;
                var renderer = renderer();
                frame.draw(target, depth, effectCamera, renderer, false);
                replayedEffectCount++;
                if (frame.feedsBloom()) replayGlow.add(frame);
            });
        }
        frameStatistics = new FrameStatistics(effects.size(), visible, culled, simulated);
    }

    private static @Nullable Track replayTrack(ActiveEffect effect) {
        var actor = effect.replaySubject();
        if (actor != null) return TemporalReplayClient.track(actor);
        var position = effect.position();
        var track = TemporalReplayClient.track(position.x, position.y, position.z);
        var center = effect.cullingCenter();
        return track != null || center == position ? track : TemporalReplayClient.track(center.x, center.y, center.z);
    }

    public void renderGlowFrame(GpuTextureView color, @Nullable GpuTextureView depth) {
        if (!initialized || lastCamera == null) return;
        for (var effect : effects) {
            if (!effect.renderVisible() || effect.isExpired() || !feedsBloom(effect)) continue;
            var camera = frameCameras.get(effect.minimumFarPlane());
            if (camera == null) continue;
            var renderer = renderer();
            effect.render(color, depth, camera, renderer, false, true);
        }
        for (var frame : replayGlow) {
            frame.draw(color, depth, frameCameras.get(frame.farPlane()), renderer(), true);
        }
    }

    private static boolean feedsBloom(ActiveEffect effect) {
        for (var spec : effect.specs()) if (spec.feedsBloom()) return true;
        return false;
    }

    /** Offscreen glow no longer triggers a bloom pass by itself. */
    public boolean hasGlowData() {
        if (!initialized) return false;
        if (!replayGlow.isEmpty()) return true;
        for (var effect : effects) {
            if (effect.renderVisible() && !effect.isExpired() && feedsBloom(effect)) return true;
        }
        return false;
    }
    /** Refresh a uniquely identified analytic effect, retaining its compiled graph and buffers. */
    public ActiveEffect spawnOrRefresh(Identifier assetId, Vector3f position, String refreshKey) {
        if (refreshKey == null || refreshKey.isEmpty()) throw new IllegalArgumentException("Empty refresh key");
        var key = normalizedKey(assetId);
        var iterator = effects.iterator();
        while (iterator.hasNext()) {
            var effect = iterator.next();
            if (effect.assetKey().equals(key) && effect.refreshKey().equals(refreshKey)) {
                if (effect.isExpired()) {
                    iterator.remove();
                    effect.stop();
                    break;
                }
                effect.refresh(refreshKey);
                effect.setPosition(position);
                return effect;
            }
        }
        var effect = spawn(assetId, position);
        effect.refresh(refreshKey);
        return effect;
    }

    public ActiveEffect spawn(Identifier assetId, Vector3f position) {
        var effect = createDetached(assetId, position);
        effects.add(effect);
        return effect;
    }

    public ActiveEffect createDetached(Identifier assetId, Vector3f position) {
        var key = normalizedKey(assetId);
        var definition = definitions.get(key);
        if (definition == null && !packLoaded && !deleted.contains(key)) {
            loadFromResourceManager(assetId);
            definition = definitions.get(key);
        }
        if (definition == null) throw new IllegalArgumentException("no vfx graph asset: " + assetId);
        var graph = definition.factory().get();
        graph.setSpawnLimit(budget.maxParticlesPerEffect());
        return new ActiveEffect(key, graph, vfxRegistry, blockRegistry, operatorRegistry, position);
    }

    private void loadFromResourceManager(Identifier assetId) {
        var path = assetId.getPath().endsWith(".json") ? assetId.getPath() : assetId.getPath() + ".json";
        var fullId = Identifier.fromNamespaceAndPath(assetId.getNamespace(), path);
        var client = Minecraft.getInstance();
        try {
            if (client != null) {
                var resource = client.getResourceManager().getResource(fullId);
                if (resource.isPresent()) {
                    try (var reader = resource.get().openAsReader()) {
                        registerAsset(assetId, new Gson().fromJson(reader, JsonObject.class));
                        return;
                    }
                }
            }
            var classpath = "/assets/" + fullId.getNamespace() + "/" + fullId.getPath();
            try (var stream = VfxGraphManager.class.getResourceAsStream(classpath)) {
                if (stream == null) return;
                try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                    registerAsset(assetId, new Gson().fromJson(reader, JsonObject.class));
                }
            }
        } catch (IOException exception) {
            throw new IllegalArgumentException("Cannot read VFX graph " + assetId, exception);
        }
    }

    public ActiveEffect spawnFollow(Identifier assetId, Entity entity) {
        var effect = spawn(assetId, new Vector3f((float) entity.getX(), (float) entity.getY(), (float) entity.getZ()));
        effect.follow(entity);
        return effect;
    }

    public void stop(ActiveEffect effect) {
        effect.stop();
    }

    public void clearEffects() {
        var removed = activeEffects();
        effects.clear();
        replayGlow.clear();
        replayedEffectCount = 0;
        frameCameras.clear();
        lastCamera = null;
        lastRenderNanos = -1;
        frameStatistics = new FrameStatistics(0, 0, 0, 0);
        var failures = new VfxCleanup();
        for (var effect : removed) failures.attempt(effect::stop);
        failures.attempt(TemporalEffectHistory::clearGraphs);
        failures.finish();
    }

    public int effectCount() {
        return effects.size();
    }

    public List<ActiveEffect> activeEffects() {
        return List.copyOf(effects);
    }

    public void reloadFromFile(Identifier assetId, Path file) throws IOException {
        reloadFromContent(assetId, Files.readString(file));
    }

    public void reloadFromContent(Identifier assetId, String jsonText) {
        registerAsset(assetId, new Gson().fromJson(jsonText, JsonObject.class));
    }

    Definition decode(JsonObject json) {
        if (json.has(VfxGraphSchemaVersion.KIND_FIELD)
                && "vfx".equals(json.get(VfxGraphSchemaVersion.KIND_FIELD).getAsString())) {
            if (json.has("version") && json.get("version").getAsInt() != VfxGraphSchemaVersion.CURRENT) {
                throw new IllegalArgumentException("Unsupported VFX version " + json.get("version"));
            }
            var system = new JsonVfxGraphCodec(metadata).decode(json);
            var outputs = new LinkedHashSet<String>();
            for (var context : system.contexts()) {
                for (var block : context.blocks()) {
                    boolean output = block.type().startsWith("vfx.block.output_");
                    if (output != (context.type() == VfxContextType.OUTPUT)) {
                        throw new IllegalArgumentException("Invalid output context for " + block.id());
                    }
                    if (output) outputs.add(block.id());
                }
            }
            if (outputs.isEmpty() || outputs.size() != system.outputs().size() || !outputs.equals(new HashSet<>(system.outputs()))) {
                throw new IllegalArgumentException("Invalid output list for " + system.id());
            }
            return new Definition(Optional.empty(),
                    () -> GraphEffect.container(system, blockRegistry, operatorRegistry, system.parameters()));
        }
        var graph = new JsonGraphCodec(metadata).decode(json);
        return new Definition(Optional.of(graph), () -> new GraphEffect(graph, vfxRegistry));
    }

    public void registerAsset(Identifier assetId, JsonObject json) {
        var key = normalizedKey(assetId);
        var next = new LinkedHashMap<>(definitions);
        var replacements = new LinkedHashMap<ActiveEffect, GraphEffect>();
        try {
            stage(key, decode(json), next, replacements);
        } catch (RuntimeException failure) {
            throw new IllegalArgumentException("Invalid VFX graph " + key + ": " + failure.getMessage(), failure);
        }
        deleted.remove(key);
        publish(next, replacements);
    }

    void replacePack(Set<Identifier> present, Map<Identifier, Definition> prepared) {
        var next = new LinkedHashMap<String, Definition>();
        var replacements = new LinkedHashMap<ActiveEffect, GraphEffect>();
        for (var id : present) {
            var key = normalizedKey(id);
            var previous = definitions.get(key);
            if (previous != null) next.put(key, previous);
            var definition = prepared.get(id);
            if (definition == null) continue;
            try {
                stage(key, definition, next, replacements);
            } catch (RuntimeException failure) {
                LOGGER.error("Cannot publish VFX graph {}", key, failure);
            }
        }
        packLoaded = true;
        deleted.clear();
        publish(next, replacements);
    }

    private void stage(String key, Definition definition, Map<String, Definition> next,
                       Map<ActiveEffect, GraphEffect> replacements) {
        var staged = new LinkedHashMap<ActiveEffect, GraphEffect>();
        for (var active : effects) {
            if (active.isStopped() || !active.assetKey().equals(key)) continue;
            var graph = definition.factory().get();
            graph.setSpawnLimit(budget.maxParticlesPerEffect());
            staged.put(active, active.prepare(graph));
        }
        if (staged.isEmpty()) definition.factory().get().close();
        next.put(key, definition);
        replacements.putAll(staged);
    }

    private void publish(Map<String, Definition> next, Map<ActiveEffect, GraphEffect> replacements) {
        var retired = new ArrayList<GraphEffect>();
        definitions = Map.copyOf(next);
        replacements.forEach((effect, graph) -> retired.add(effect.replace(graph)));
        var failures = new VfxCleanup();
        for (var effect : activeEffects()) {
            if (definitions.containsKey(effect.assetKey())) continue;
            effects.remove(effect);
            failures.attempt(effect::stop);
        }
        for (var graph : retired) failures.attempt(graph::close);
        failures.finish();
    }

    void removeAsset(Identifier assetId) {
        var key = normalizedKey(assetId);
        var next = new LinkedHashMap<>(definitions);
        next.remove(key);
        deleted.add(key);
        publish(next, Map.of());
    }

    public void invalidateAll() {
        definitions = Map.of();
        packLoaded = false;
        deleted.clear();
    }

    record Definition(Optional<Graph> flat, Supplier<GraphEffect> factory) {
    }

}
