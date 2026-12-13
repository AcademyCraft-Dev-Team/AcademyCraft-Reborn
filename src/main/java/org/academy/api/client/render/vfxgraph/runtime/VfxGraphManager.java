package org.academy.api.client.render.vfxgraph.runtime;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import org.academy.AcademyCraft;
import org.academy.api.client.render.graph.assets.GraphAssets;
import org.academy.api.client.render.graph.model.Graph;
import org.academy.api.client.render.graph.registry.SimpleNodeRegistry;
import org.academy.api.client.render.graph.serialize.JsonGraphCodec;
import org.academy.api.client.render.vfxgraph.model.VfxSystem;
import org.academy.api.client.render.vfxgraph.nodes.VfxBlockRegistry;
import org.academy.api.client.render.vfxgraph.nodes.VfxBlocks;
import org.academy.api.client.render.vfxgraph.nodes.VfxNodeRegistry;
import org.academy.api.client.render.vfxgraph.nodes.VfxNodes;
import org.academy.api.client.render.vfxgraph.operator.VfxOperatorRegistry;
import org.academy.api.client.render.vfxgraph.operator.VfxOperators;
import org.academy.api.client.render.vfxgraph.render.GraphCamera;
import org.academy.api.client.render.vfxgraph.render.RenderSpec;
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

/**
 * 客户端 VFX 图效果管理器（M15-01）：tick/render 循环接入，spawn/停止，资产重载，池化/剔除。
 *
 * <p>单例（仿 {@code VfxManager.INSTANCE}）。持有共享 [VfxNodeRegistry]（游戏内首次接线
 * {@link VfxNodes#registerAll}）与 [GraphAssets]（复用 M7 缓存 + 迁移链）、按拓扑共享的渲染器池。
 * M27 支持容器资产（{@code kind:"vfx"} → [VfxSystem] + [VfxSystemSimulator]），扁平资产（旧 schema）仍可加载。
 * 生命周期由 {@code AcademyCraftClient} 接入（init/tick/close）。</p>
 */
public final class VfxGraphManager {
    private static final Logger LOGGER = AcademyCraft.getLogger();
    public static final VfxGraphManager INSTANCE = new VfxGraphManager();

    private final SimpleNodeRegistry metadata = new SimpleNodeRegistry();
    private final VfxNodeRegistry vfxRegistry = new VfxNodeRegistry();
    private final VfxBlockRegistry blockRegistry = new VfxBlockRegistry();
    private final VfxOperatorRegistry operatorRegistry = new VfxOperatorRegistry();
    private final GraphAssets assets;
    private final Map<String, VfxSystem> containerAssets = new LinkedHashMap<>();
    private final EffectBudget budget = new EffectBudget();
    private final Set<ActiveEffect> effects = new LinkedHashSet<>();
    private final List<TemporalGraphFrame> replayGlow = new ArrayList<>();
    private final Map<List<RenderSpec>, VfxGraphRenderer> rendererPool = new LinkedHashMap<>();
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
        assets = new GraphAssets(new JsonGraphCodec(metadata));
    }

    public GraphAssets assets() {
        return assets;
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
        stopFileWatcher();
        clearEffects();
        for (var renderer : rendererPool.values()) {
            renderer.close();
        }
        rendererPool.clear();
        initialized = false;
    }

    /**
     * dev 模式启动文件监听（M15-05）。
     */
    public void startFileWatcher(Path root) {
        if (fileWatcher != null) {
            return;
        }
        try {
            var watcher = new GraphFileWatcher(root);
            watcher.registerTree();
            watcher.startLoop();
            fileWatcher = watcher;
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
     */
    /** Explicit simulation for tools/tests. In-game frame simulation is owned by renderFrame. */
    public void tick(float dt) {
        if (!initialized) return;
        var iterator = effects.iterator();
        while (iterator.hasNext()) {
            var effect = iterator.next();
            if (effect.updateFrame(dt, lastCamera, 0)) { iterator.remove(); continue; }
            if (budget.canSpawnMore(effect.effect().buffer().count())) effect.simulate(dt);
        }
    }

    public record FrameStatistics(int active, int visible, int culled, int simulated) {}
    private FrameStatistics frameStatistics = new FrameStatistics(0, 0, 0, 0);
    private int replayedEffectCount;
    private final Map<Float, GraphCamera> frameCameras = new HashMap<>();
    public FrameStatistics frameStatistics() { return frameStatistics; }
    /** Historical graphs submitted to the last main pass, independent of the live effect count. */
    public int replayedEffectCount() { return replayedEffectCount; }

    /** Submission totals for the current renderer pool; request snapshots outside frame timing. */
    public VfxGraphRenderer.InstancingStatistics instancingStatistics() {
        long draws = 0, instances = 0, triangles = 0, bytes = 0, skipped = 0;
        for (var renderer : rendererPool.values()) {
            var stats = renderer.instancingStatistics();
            draws += stats.drawCalls(); instances += stats.instances(); triangles += stats.materialTriangles();
            bytes += stats.uploadedBytes(); skipped += stats.zeroAlphaSkipped();
        }
        return new VfxGraphRenderer.InstancingStatistics(draws, instances, triangles, bytes, skipped);
    }

    /** Cull before simulation, vertex building, staging and draw submission. */
    public void renderFrame(GpuTextureView target, @Nullable GpuTextureView depth, GraphCamera camera) {
        if (!initialized) return;
        lastCamera = camera;
        frameCameras.clear();
        boolean paused = Minecraft.getInstance().isPaused();
        long now = System.nanoTime();
        float elapsed = paused ? 0f : lastRenderNanos <= 0 ? 1f / 60f
                : (now - lastRenderNanos) / 1e9f;
        float dt = Math.min(elapsed, 0.1f);
        lastRenderNanos = now;
        float partialTick = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
        int visible = 0, culled = 0, simulated = 0;
        budget.beginCurveStripFrame();
        replayGlow.clear();
        replayedEffectCount = 0;
        boolean temporal = TemporalReplayClient.active();
        if (temporal) TemporalEffectHistory.beginGraphs();
        var iterator = effects.iterator();
        while (iterator.hasNext()) {
            var effect = iterator.next();
            var track = temporal ? replayTrack(effect) : null;
            if (track != null && track.playing()) {
                effect.hideDuringReplay();
                if (effect.isExpired()) {
                    effect.stop();
                    iterator.remove();
                }
                continue;
            }
            // Frame bindings may use the previous visibility result to skip expensive scene queries.
            // Publish the current result below, after anchors and their bounds have been updated.
            // Lifetime follows elapsed game presentation time even when simulation steps are capped.
            if (effect.updateFrame(elapsed, camera, partialTick)) { iterator.remove(); continue; }
            // Procedural anchors and actor bindings can change during the update above.
            if (temporal) {
                track = replayTrack(effect);
                if (track != null && track.playing()) {
                    effect.hideDuringReplay();
                    continue;
                }
            }
            var effectCamera = frameCameras.computeIfAbsent(effect.minimumFarPlane(),
                    far -> camera.withMinimumFarPlane(far));
            float radius = effect.cullingRadius(budget.effectRadius());
            boolean draw = effect.frameVisible() && (effect.alwaysVisible()
                    || (budget.shouldRender(effectCamera.position(), effect.cullingCenter(), radius,
                            effect.renderDistance(budget.maxRenderDistance()))
                    && budget.sphereInFrustum(effectCamera.projection(), effectCamera.viewRotation(),
                            effectCamera.position(), effect.cullingCenter(), radius)));
            // Analytic callers using frameVisible manage their own presentation clock.
            if (!paused && effect.frameVisible() && budget.canSpawnMore(effect.effect().buffer().count())) {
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
            visible++;
            var renderer = rendererPool.computeIfAbsent(effect.specs(), k -> new VfxGraphRenderer());
            effect.render(target, depth, effectCamera, renderer, false, false);
        }
        if (temporal) {
            TemporalEffectHistory.replayGraphs(partialTick, frame -> {
                var effectCamera = frameCameras.computeIfAbsent(frame.farPlane(), camera::withMinimumFarPlane);
                if (!frame.visible(effectCamera, budget)) return;
                var renderer = rendererPool.computeIfAbsent(frame.specs(), ignored -> new VfxGraphRenderer());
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
            var renderer = rendererPool.computeIfAbsent(effect.specs(), k -> new VfxGraphRenderer());
            effect.render(color, depth, camera, renderer, false, true);
        }
        for (var frame : replayGlow) {
            frame.draw(color, depth, frameCameras.get(frame.farPlane()), rendererPool.get(frame.specs()), true);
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
        var key = normalizedKey(assetId);
        var container = containerAssets.get(key);
        var graph = assets.get(key);
        if (container == null && graph == null) {
            // 懒加载兜底：重载监听可能尚未装载（或未命中），直接从资源管理器/classpath 读取。
            // 容器 schema（kind:"vfx"）会写入 containerAssets 并返回 null Graph —— 必须再查一次容器缓存。
            loadFromResourceManager(assetId);
            container = containerAssets.get(key);
            graph = assets.get(key);
        }
        if (container != null) {
            var effect = new ActiveEffect(key, container, vfxRegistry, blockRegistry, operatorRegistry, position);
            effects.add(effect);
            return effect;
        }
        if (graph == null) {
            throw new IllegalArgumentException("no vfx graph asset: " + assetId);
        }
        var effect = new ActiveEffect(key, graph, vfxRegistry, position);
        effects.add(effect);
        return effect;
    }

    /**
     * 资产键统一为不带 .json 的 identifier 字符串（与命令/API 入参一致）。
     */
    private static String normalizedKey(Identifier assetId) {
        var s = assetId.toString();
        return s.endsWith(".json") ? s.substring(0, s.length() - 5) : s;
    }

    /**
     * 从游戏资源管理器或 classpath 按 identifier（如 {@code academy:vfxgraph/minimal_burst}）读取并缓存图资产。
     * 容器 schema（{@code kind:"vfx"}）解码进 [VfxSystem] 缓存，否则进扁平 [GraphAssets]。
     *
     * <p>资源管理器/classpath 查找需带 .json 完整路径（getResource 不自动补扩展名），
     * 缓存键仍用去掉 .json 的 id。dev 模式下资源管理器可能未挂载 {@code src/main/resources}，
     * 故 classpath 兜底。</p>
     */
    private @Nullable Graph loadFromResourceManager(Identifier assetId) {
        var key = normalizedKey(assetId);
        var path = assetId.getPath().endsWith(".json") ? assetId.getPath() : assetId.getPath() + ".json";
        var fullId = Identifier.fromNamespaceAndPath(assetId.getNamespace(), path);
        try {
            var resourceManager = Minecraft.getInstance().getResourceManager();
            var resource = resourceManager.getResource(fullId).orElse(null);
            if (resource != null) {
                try (var reader = resource.openAsReader()) {
                    return decodeAsset(key, new Gson().fromJson(reader, JsonObject.class));
                }
            }
        } catch (Exception ignored) {
            // 资源管理器路径失败则走 classpath 兜底
        }
        var classpathPath = "/assets/" + fullId.getNamespace() + "/" + fullId.getPath();
        try (var stream = VfxGraphManager.class.getResourceAsStream(classpathPath)) {
            if (stream == null) {
                return null;
            }
            try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                return decodeAsset(key, new Gson().fromJson(reader, JsonObject.class));
            }
        } catch (Exception exception) {
            LOGGER.debug("Unable to lazily load vfx graph asset {}", assetId, exception);
            return null;
        }
    }

    /**
     * 按 schema 解码并缓存：容器进 containerAssets，扁平进 GraphAssets。返回扁平 Graph（容器返回 null）。
     */
    private @Nullable Graph decodeAsset(String key, JsonObject json) {
        if (isContainerJson(json)) {
            try {
                var system = new JsonVfxGraphCodec(metadata).decode(json);
                containerAssets.put(key, system);
                return null;
            } catch (Exception exception) {
                LOGGER.error("Unable to decode container vfx graph asset: " + key, exception);
                return null;
            }
        }
        return assets.load(key, json);
    }

    private static boolean isContainerJson(JsonObject json) {
        try {
            return json.has(VfxGraphSchemaVersion.KIND_FIELD)
                    && "vfx".equals(json.get(VfxGraphSchemaVersion.KIND_FIELD).getAsString());
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * spawn 并跟随实体（每 tick 对齐实体位置，实体移除即停）。
     */
    public ActiveEffect spawnFollow(Identifier assetId, Entity entity) {
        var effect = spawn(assetId, new Vector3f((float) entity.getX(), (float) entity.getY(), (float) entity.getZ()));
        effect.follow(entity);
        return effect;
    }

    public void stop(ActiveEffect effect) {
        effect.stop();
    }

    public void clearEffects() {
        effects.clear();
        replayGlow.clear();
        replayedEffectCount = 0;
        TemporalEffectHistory.clearGraphs();
    }

    public int effectCount() {
        return effects.size();
    }

    /** Stable diagnostic snapshot for runtime previews and integration checks. */
    public List<ActiveEffect> activeEffects() { return List.copyOf(effects); }

    /**
     * 从磁盘文件加载/重载单个资产（dev 热重载，M15-05）。
     */
    public void reloadFromFile(Identifier assetId, Path file) throws IOException {
        reloadFromContent(assetId, Files.readString(file));
    }

    /**
     * 以已读取的 JSON 文本加载/重载单个资产（供主线程/后台线程调用）。
     */
    public void reloadFromContent(Identifier assetId, String jsonText) {
        var key = assetId.toString();
        var json = new Gson().fromJson(jsonText, JsonObject.class);
        if (isContainerJson(json)) {
            var system = new JsonVfxGraphCodec(metadata).decode(json);
            containerAssets.put(key, system);
            reloadEffects(key, system);
            return;
        }
        var graph = assets.load(key, json);
        if (graph != null) {
            reloadEffects(key, graph);
        }
    }

    /**
     * 注册（或重载）一个资产并刷新使用它的存活效果。解码失败则跳过（不中断重载）。
     */
    public void registerAsset(Identifier assetId, JsonObject json) {
        var key = assetId.toString();
        if (isContainerJson(json)) {
            try {
                var system = new JsonVfxGraphCodec(metadata).decode(json);
                containerAssets.put(key, system);
                reloadEffects(key, system);
            } catch (Exception exception) {
                LOGGER.error("Unable to decode container vfx graph asset: " + key, exception);
            }
            return;
        }
        var graph = assets.load(key, json);
        if (graph != null) {
            reloadEffects(key, graph);
        }
    }

    /**
     * 全量失效（资源重载触发，F3+T）。
     */
    public void invalidateAll() {
        assets.invalidateAll();
        containerAssets.clear();
        replayGlow.clear();
        replayedEffectCount = 0;
        TemporalEffectHistory.clearGraphs();
    }

    private void reloadEffects(String key, Graph graph) {
        for (var effect : effects) {
            if (effect.assetKey().equals(key)) {
                effect.reload(graph);
            }
        }
    }

    private void reloadEffects(String key, VfxSystem system) {
        for (var effect : effects) {
            if (effect.assetKey().equals(key)) {
                effect.reload(system);
            }
        }
    }
}
