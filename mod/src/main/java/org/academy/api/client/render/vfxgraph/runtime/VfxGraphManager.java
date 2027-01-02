package org.academy.api.client.render.vfxgraph.runtime;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.academy.AcademyCraft;
import org.academy.AcademyVisualServices;
import org.academy.api.client.compatibility.IrisIntegration;
import org.academy.api.client.render.gpu.GpuTextureView;
import org.academy.api.client.render.graph.model.Graph;
import org.academy.api.client.render.graph.registry.SimpleNodeRegistry;
import org.academy.api.client.render.graph.serialize.JsonGraphCodec;
import org.academy.api.client.render.state.ChunkSectionLayer;
import org.academy.api.client.render.state.PoseTransforms;
import org.academy.api.client.render.state.SubmitNodeCollector;
import org.academy.api.client.render.vfxgraph.GraphEffect;
import org.academy.api.client.render.vfxgraph.block.BlockGeometryFrame;
import org.academy.api.client.render.vfxgraph.model.VfxContextType;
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
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Supplier;

public final class VfxGraphManager {
    public static final VfxGraphManager INSTANCE = new VfxGraphManager();
    private static final Logger LOGGER = AcademyCraft.getLogger();
    private static final int BLOCK_VERTEX_STRIDE = (3 + 2 + 4) * Float.BYTES + 2 * Short.BYTES + 4 * Byte.BYTES;
    private final SimpleNodeRegistry metadata = new SimpleNodeRegistry();
    private final VfxNodeRegistry vfxRegistry = new VfxNodeRegistry();
    private final VfxBlockRegistry blockRegistry = new VfxBlockRegistry();
    private final VfxOperatorRegistry operatorRegistry = new VfxOperatorRegistry();
    private final Set<String> deleted = new HashSet<>();
    private final Map<ResourceLocation, JsonObject> pendingAssets = new LinkedHashMap<>();
    private final EffectBudget budget = new EffectBudget();
    private final Set<ActiveEffect> effects = new LinkedHashSet<>();
    private final Map<Float, GraphCamera> frameCameras = new HashMap<>();
    private final List<TemporalGraphFrame> replayFrames = new ArrayList<>();
    private Map<String, Definition> definitions = Map.of();
    private boolean packLoaded;
    private @Nullable VfxGraphRenderer worldRenderer;
    private @Nullable GraphFileWatcher fileWatcher;
    private @Nullable PendingPack pendingPack;
    private boolean blocksRegistered;
    private boolean initialized;
    private long lastRenderNanos = -1;
    private @Nullable GraphCamera lastCamera;
    private FrameStatistics frameStatistics = new FrameStatistics(0, 0, 0, 0);

    VfxGraphManager() {
        VfxNodes.registerAll(metadata, vfxRegistry);
        VfxOperators.registerAll(metadata, operatorRegistry);
    }

    static float frameDelta(long previous, long now, boolean paused) {
        if (paused) return 0;
        return previous <= 0 ? 1f / 60f : Math.clamp((now - previous) / 1e9f, 0, 0.1f);
    }

    static float scaledDelta(float elapsed, float rate) {
        return Float.isFinite(rate) && rate > 0 ? Math.min(elapsed * rate, 2f) : 0;
    }

    private static boolean feedsBloom(ActiveEffect effect) {
        for (var spec : effect.specs()) if (spec.feedsBloom()) return true;
        return false;
    }

    private static void submitBlockGeometry(PoseStack poseStack, SubmitNodeCollector output,
                                            Vector3f cameraPos, BlockGeometryFrame frame) {
        var worldPose = new PoseStack();
        PoseTransforms.copy(worldPose.last(), poseStack.last());
        worldPose.translate(-cameraPos.x, -cameraPos.y, -cameraPos.z);
        var vertices = frame.layerVertices();
        var counts = frame.layerVertexCounts();
        for (var layer : ChunkSectionLayer.values()) {
            var index = layer.ordinal();
            if (counts[index] == 0) continue;
            var layerVertices = vertices[index];
            output.submitCustomGeometry(
                    worldPose,
                    shaderPackRenderType(layer),
                    (pose, buffer) -> putShaderPackVertices(pose, buffer, layerVertices, counts[index])
            );
        }
    }

    private static RenderType shaderPackRenderType(ChunkSectionLayer layer) {
        return switch (layer) {
            case SOLID -> RenderType.solid();
            case CUTOUT -> RenderType.cutout();
            case TRANSLUCENT -> RenderType.translucentMovingBlock();
        };
    }

    private static void putShaderPackVertices(PoseStack.Pose pose, VertexConsumer output,
                                              ByteBuffer vertices, int vertexCount) {
        var stream = vertices.duplicate().order(vertices.order());
        stream.limit(stream.position() + vertexCount * BLOCK_VERTEX_STRIDE);
        for (var index = 0; index < vertexCount; index++) {
            var x = stream.getFloat();
            var y = stream.getFloat();
            var z = stream.getFloat();
            var u = stream.getFloat();
            var v = stream.getFloat();
            var red = colorChannel(stream.getFloat());
            var green = colorChannel(stream.getFloat());
            var blue = colorChannel(stream.getFloat());
            var alpha = colorChannel(stream.getFloat());
            var blockLight = Short.toUnsignedInt(stream.getShort());
            var skyLight = Short.toUnsignedInt(stream.getShort());
            var normalX = unpackNormal(stream.get());
            var normalY = unpackNormal(stream.get());
            var normalZ = unpackNormal(stream.get());
            stream.get();

            output.addVertex(pose, x, y, z)
                    .setColor(red, green, blue, alpha)
                    .setUv(u, v)
                    .setLight(blockLight | skyLight << 16)
                    .setNormal(pose, normalX, normalY, normalZ);
        }
    }

    private static int colorChannel(float value) {
        return Math.clamp(Math.round(value * 255.0f), 0, 255);
    }

    private static float unpackNormal(byte component) {
        return Math.max(-1.0f, component / 127.0f);
    }

    private static String normalizedKey(ResourceLocation assetId) {
        var s = assetId.toString();
        return s.endsWith(".json") ? s.substring(0, s.length() - 5) : s;
    }

    private VfxGraphRenderer renderer() {
        if (worldRenderer == null) {
            worldRenderer = new VfxGraphRenderer();
            worldRenderer.beginFrame();
        }
        return worldRenderer;
    }

    public Optional<Graph> flatAsset(ResourceLocation assetId) {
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

    public void init() {
        if (!blocksRegistered) {
            VfxBlocks.registerAll(metadata, blockRegistry);
            blocksRegistered = true;
            var pack = pendingPack;
            pendingPack = null;
            if (pack != null) replacePack(pack.present(), pack.prepared());
            pendingAssets.forEach(this::registerAsset);
            pendingAssets.clear();
        }
        initialized = true;
    }

    public void close() {
        initialized = false;
        var failures = new VfxCleanup();
        failures.attempt(this::stopFileWatcher);
        failures.attempt(this::clearEffects);
        invalidateAll();
        var renderer = worldRenderer;
        worldRenderer = null;
        if (renderer != null) failures.attempt(renderer::close);
        failures.finish();
    }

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

    public void tick(float dt) {
        if (!initialized) return;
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

    public FrameStatistics frameStatistics() {
        return frameStatistics;
    }

    public void renderFrame(GpuTextureView target, @Nullable GpuTextureView depth, GraphCamera camera) {
        if (!initialized) return;
        if (worldRenderer != null) worldRenderer.beginFrame();
        try (var batch = new VfxGraphRenderer.Batch(this::renderer)) {
            renderFrame(target, depth, camera, batch);
        }
    }

    private void renderFrame(GpuTextureView target, @Nullable GpuTextureView depth, GraphCamera camera,
                             VfxGraphRenderer.Batch batch) {
        lastCamera = camera;
        frameCameras.clear();
        replayFrames.clear();
        boolean temporal = AcademyVisualServices.beginGraphs();
        var now = AcademyVisualServices.frameNanos();
        var dt = frameDelta(lastRenderNanos, now, Minecraft.getInstance().isPaused());
        lastRenderNanos = now;
        var partialTick = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
        int visible = 0, culled = 0, simulated = 0;
        for (var effect : activeEffects()) {
            effect.setRenderVisible(false);
            GraphCamera effectCamera;
            try {
                if (effect.isExpired()) {
                    effects.remove(effect);
                    effect.stop();
                    continue;
                }
                var independentBlocks = effect.hasIndependentBlockTimeline();
                var managedReplay = temporal && !independentBlocks;
                var track = managedReplay ? AcademyVisualServices.replay(effect) : null;
                if (track != null && track.playing()) continue;
                float rate = AcademyVisualServices.rate(effect);
                float elapsed = scaledDelta(dt, rate);
                effect.effect().setSpawnLimit(budget.maxParticlesPerEffect());
                if (effect.updateFrame(elapsed, camera, partialTick)) {
                    effects.remove(effect);
                    continue;
                }
                if (managedReplay) {
                    track = AcademyVisualServices.replay(effect);
                    if (track != null && track.playing()) continue;
                }
                effectCamera = frameCameras.computeIfAbsent(effect.minimumFarPlane(), camera::withMinimumFarPlane);
                var radius = effect.cullingRadius(budget.effectRadius());
                var draw = effect.frameVisible() && (effect.alwaysVisible()
                        || (budget.shouldRender(effectCamera.position(), effect.cullingCenter(), radius,
                        effect.renderDistance(budget.maxRenderDistance()))
                        && budget.sphereInFrustum(effectCamera.projection(), effectCamera.viewRotation(),
                        effectCamera.position(), effect.cullingCenter(), radius)));
                if (elapsed > 0 && effect.frameVisible()) {
                    var step = effect.simulationStep(elapsed, draw);
                    if (step > 0) {
                        effect.effect().tick(step, now);
                        simulated++;
                    }
                }
                if (effect.isStopped()) continue;
                if (independentBlocks && effect.frameVisible()) effect.effect().sampleBlockGeometry(now);
                if (track != null && effect.frameVisible()) track.capture(effect, budget);
                if (!draw) {
                    culled++;
                    continue;
                }
            } catch (RuntimeException failure) {
                discard(effect, "frame preparation", failure);
                continue;
            }
            visible++;
            effect.setRenderVisible(true);
            effect.render(target, depth, effectCamera, batch.renderer(), false, false);
        }
        if (temporal) {
            AcademyVisualServices.replayGraphs(partialTick, frame -> {
                var view = frameCameras.computeIfAbsent(frame.farPlane(), camera::withMinimumFarPlane);
                if (!frame.visible(view, budget)) return;
                frame.draw(target, depth, view, batch.renderer(), false);
                replayFrames.add(frame);
            });
        }
        frameStatistics = new FrameStatistics(effects.size(), visible, culled, simulated);
    }

    public void renderGlowFrame(GpuTextureView color, @Nullable GpuTextureView depth) {
        if (!initialized || lastCamera == null) return;
        try (var batch = new VfxGraphRenderer.Batch(this::renderer)) {
            for (var effect : effects) {
                if (!effect.renderVisible() || effect.isExpired() || !feedsBloom(effect)) continue;
                var camera = frameCameras.get(effect.minimumFarPlane());
                if (camera == null) continue;
                effect.render(color, depth, camera, batch.renderer(), false, true);
            }
            for (var frame : replayFrames) {
                if (!frame.feedsBloom()) continue;
                frame.draw(color, depth, frameCameras.get(frame.farPlane()), batch.renderer(), true);
            }
        }
    }

    public void renderDistortionFrame(GpuTextureView target) {
        if (!initialized || lastCamera == null) return;
        for (var effect : effects) {
            if (!effect.renderVisible() || effect.isExpired()) continue;
            var camera = frameCameras.get(effect.minimumFarPlane());
            if (camera == null) continue;
            var specs = effect.specs();
            if (specs.stream().noneMatch(s -> s.geometry() == RenderSpec.Geometry.DISTORTION_RING)) continue;
            var renderer = renderer();
            var buffer = effect.effect().buffer();
            var transform = effect.worldTransform();
            for (var spec : specs) {
                if (spec.geometry() == RenderSpec.Geometry.DISTORTION_RING) {
                    renderer.renderDistortionRings(target, buffer, spec, effect.distortionRing(spec), transform, camera);
                }
            }
        }
        for (var frame : replayFrames) {
            for (var ring : frame.rings()) {
                renderer().renderDistortionRings(target, frame.particles(), ring.spec(),
                        ring.settings(), frame.transform(), frameCameras.get(frame.farPlane()));
            }
        }
    }

    public void renderScreenFlashFrame(GpuTextureView target) {
        if (!initialized) return;
        var sources = new ArrayList<VfxGraphRenderer.ScreenFlashSource>();
        VfxGraphRenderer renderer = null;
        for (var effect : effects) {
            if (!effect.renderVisible() || effect.isExpired()) continue;
            var specs = effect.specs();
            if (specs.stream().noneMatch(s -> s.geometry() == RenderSpec.Geometry.SCREEN_FLASH)) continue;
            if (renderer == null) {
                renderer = renderer();
            }
            sources.add(new VfxGraphRenderer.ScreenFlashSource(
                    effect.effect().buffer(), specs, effect.flashCap()));
        }
        for (var frame : replayFrames) {
            var flash = frame.flash();
            if (flash == null) continue;
            if (renderer == null) renderer = renderer();
            sources.add(flash);
        }
        if (renderer != null) {
            renderer.renderScreenFlash(target, sources);
        }
    }

    public boolean hasGlowData() {
        for (var frame : replayFrames) if (frame.feedsBloom()) return true;
        if (!initialized) return false;
        for (var effect : effects) {
            if (effect.renderVisible() && !effect.isExpired() && feedsBloom(effect)) return true;
        }
        return false;
    }

    public void submitWorldGeometry(PoseStack poseStack, SubmitNodeCollector output, Vector3f cameraPos) {
        if (!initialized || !IrisIntegration.isShaderPackInUse()) return;
        long frameId = AcademyVisualServices.frameNanos();
        for (var effect : activeEffects()) {
            if (effect.isExpired() || !effect.frameVisible()) continue;
            if (effect.specs().stream().noneMatch(s -> s.geometry() == RenderSpec.Geometry.BLOCK_QUADS)) continue;
            try {
                effect.effect().sampleBlockGeometry(frameId);
            } catch (RuntimeException failure) {
                discard(effect, "block extraction", failure);
                continue;
            }
            var frame = effect.blockGeometryFrame();
            if (frame == null || frame.isEmpty()) continue;
            submitBlockGeometry(poseStack, output, cameraPos, frame);
        }
    }

    public ActiveEffect spawnOrRefresh(ResourceLocation assetId, Vector3f position, String refreshKey) {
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

    public ActiveEffect spawn(ResourceLocation assetId, Vector3f position) {
        var effect = createDetached(assetId, position);
        effects.add(effect);
        return effect;
    }

    public ActiveEffect createDetached(ResourceLocation assetId, Vector3f position) {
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

    private void loadFromResourceManager(ResourceLocation assetId) {
        var path = assetId.getPath().endsWith(".json") ? assetId.getPath() : assetId.getPath() + ".json";
        var fullId = ResourceLocation.fromNamespaceAndPath(assetId.getNamespace(), path);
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

    public ActiveEffect spawnFollow(ResourceLocation assetId, Entity entity) {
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
        replayFrames.clear();
        frameCameras.clear();
        if (worldRenderer != null) worldRenderer.beginFrame();
        lastCamera = null;
        lastRenderNanos = -1;
        frameStatistics = new FrameStatistics(0, 0, 0, 0);
        var failures = new VfxCleanup();
        for (var effect : removed) failures.attempt(effect::stop);
        failures.attempt(AcademyVisualServices::clearGraphs);
        failures.finish();
    }

    public int effectCount() {
        return effects.size();
    }

    public List<ActiveEffect> activeEffects() {
        return List.copyOf(effects);
    }

    public void reloadFromFile(ResourceLocation assetId, Path file) throws IOException {
        reloadFromContent(assetId, Files.readString(file));
    }

    public void reloadFromContent(ResourceLocation assetId, String jsonText) {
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

    public void registerAsset(ResourceLocation assetId, JsonObject json) {
        if (!blocksRegistered) {
            pendingAssets.put(assetId, json);
            return;
        }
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

    private record PendingPack(Set<ResourceLocation> present, Map<ResourceLocation, Definition> prepared) {
    }

    void replacePack(Set<ResourceLocation> present, Map<ResourceLocation, Definition> prepared) {
        if (!blocksRegistered) {
            pendingPack = new PendingPack(new LinkedHashSet<>(present), new LinkedHashMap<>(prepared));
            return;
        }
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

    void removeAsset(ResourceLocation assetId) {
        var key = normalizedKey(assetId);
        var next = new LinkedHashMap<>(definitions);
        next.remove(key);
        deleted.add(key);
        publish(next, Map.of());
    }

    public void invalidateAll() {
        pendingPack = null;
        pendingAssets.clear();
        definitions = Map.of();
        packLoaded = false;
        deleted.clear();
    }

    record Definition(Optional<Graph> flat, Supplier<GraphEffect> factory) {
    }

    public record FrameStatistics(int active, int visible, int culled, int simulated) {
    }
}
