package org.academy.api.client.render.vfxgraph;

import org.academy.api.client.render.gpu.GpuTextureView;
import org.academy.api.client.render.graph.model.Graph;
import org.academy.api.client.render.graph.model.GraphNode;
import org.academy.api.client.render.graph.model.GraphParameter;
import org.academy.api.client.render.graph.type.Value;
import org.academy.api.client.render.vfxgraph.block.BlockGeometryBuffer;
import org.academy.api.client.render.vfxgraph.block.BlockGeometryFrame;
import org.academy.api.client.render.vfxgraph.block.EffectBlockGeometrySource;
import org.academy.api.client.render.vfxgraph.curve.CurveBuffer;
import org.academy.api.client.render.vfxgraph.curve.EffectCurveSource;
import org.academy.api.client.render.vfxgraph.instance.EffectInstanceGeometrySource;
import org.academy.api.client.render.vfxgraph.instance.InstanceGeometryBuffer;
import org.academy.api.client.render.vfxgraph.model.VfxBlock;
import org.academy.api.client.render.vfxgraph.model.VfxContext;
import org.academy.api.client.render.vfxgraph.model.VfxSystem;
import org.academy.api.client.render.vfxgraph.nodes.VfxBlockRegistry;
import org.academy.api.client.render.vfxgraph.nodes.VfxNodeRegistry;
import org.academy.api.client.render.vfxgraph.operator.VfxOperatorRegistry;
import org.academy.api.client.render.vfxgraph.render.GraphCamera;
import org.academy.api.client.render.vfxgraph.render.RenderSpec;
import org.academy.api.client.render.vfxgraph.render.VfxGraphRenderer;
import org.academy.api.client.render.vfxgraph.render.WorldTransform;
import org.academy.api.client.render.vfxgraph.shape.SurfaceOcclusionSampler;
import org.academy.api.client.render.vfxgraph.shape.SurfaceProjector;
import org.academy.api.client.render.vfxgraph.shape.SurfaceSampler;
import org.academy.api.client.render.vfxgraph.sim.ParticleBuffer;
import org.academy.api.client.render.vfxgraph.sim.VfxSimulator;
import org.academy.api.client.render.vfxgraph.sim.VfxSystemSimulator;
import org.jspecify.annotations.Nullable;
import java.util.*;

public final class GraphEffect implements AutoCloseable {
    private final Runnable rebuildPlan;
    private final List<GraphParameter> parameters;
    private final Map<String, Map<String, String>> overrides = new HashMap<>();
    private final Map<String, Value> liveParams = new HashMap<>();
    private List<RenderSpec> specs = List.of();
    private long blockFrameId = Long.MIN_VALUE;
    private long standaloneFrame;
    private int spawnLimit = Integer.MAX_VALUE;
    private @Nullable VfxSimulator simulator;
    private @Nullable VfxSystemSimulator systemSimulator;
    private @Nullable VfxGraphRenderer renderer;
    private float simTimeSeconds;
    private @Nullable InstanceGeometryBuffer instanceGeometry;
    private @Nullable EffectInstanceGeometrySource instanceGeometrySource;
    private @Nullable BlockGeometryBuffer blockGeometry;
    private @Nullable EffectBlockGeometrySource blockGeometrySource;
    private boolean dirty;

    public GraphEffect(Graph graph, VfxNodeRegistry registry) {
        parameters = graph.parameters();
        rebuildPlan = () -> {
            var nodes = graph.nodes().stream().map(node -> new GraphNode(node.id(), node.type(),
                    properties(node.id(), node.properties()), node.ports(), node.x(), node.y())).toList();
            var outputs = nodes.stream().filter(n -> n.type().startsWith("vfx.output_"))
                    .map(RenderSpec::fromOutputNode).toList();
            simulator = new VfxSimulator(nodes, registry, 0L, parameters);
            specs = outputs.isEmpty() ? List.of(RenderSpec.DEFAULT) : outputs;
        };
        rebuildPlan.run();
    }

    private GraphEffect(VfxSystem system, VfxBlockRegistry blockRegistry,
                        VfxOperatorRegistry operatorRegistry, List<GraphParameter> parameters) {
        this.parameters = List.copyOf(parameters);
        rebuildPlan = () -> {
            var source = overrides.isEmpty() ? system : applyOverrides(system);
            var outputs = systemSpecs(source);
            var next = new VfxSystemSimulator(source, blockRegistry, operatorRegistry, 0L, this.parameters);
            if (systemSimulator != null) systemSimulator.transferSourcesTo(next);
            systemSimulator = next;
            specs = outputs;
        };
        rebuildPlan.run();
    }

    public static GraphEffect container(VfxSystem system, VfxBlockRegistry blockRegistry,
                                        VfxOperatorRegistry operatorRegistry, List<GraphParameter> parameters) {
        return new GraphEffect(system, blockRegistry, operatorRegistry, parameters);
    }

    private static List<RenderSpec> systemSpecs(VfxSystem system) {
        var out = new ArrayList<RenderSpec>();
        for (var context : system.contexts()) {
            for (var block : context.blocks()) {
                if (block.type().startsWith("vfx.block.output_")) {
                    out.add(RenderSpec.fromOutputNode(new GraphNode(
                            block.id(), block.type(), block.properties(), block.ports(), 0f, 0f)));
                }
            }
        }
        return out.isEmpty() ? List.of(RenderSpec.DEFAULT) : List.copyOf(out);
    }

    private Map<String, String> properties(String id, Map<String, String> original) {
        var changes = overrides.get(id);
        if (changes == null) return original;
        var result = new HashMap<>(original);
        result.putAll(changes);
        return result;
    }

    private VfxSystem applyOverrides(VfxSystem system) {
        var contexts = new ArrayList<VfxContext>();
        for (var context : system.contexts()) {
            var blocks = context.blocks().stream().map(block -> new VfxBlock(block.id(), block.type(),
                    properties(block.id(), block.properties()), block.ports())).toList();
            contexts.add(new VfxContext(context.id(), context.type(), context.name(), blocks, context.x(), context.y()));
        }
        return new VfxSystem(system.id(), contexts, system.operators(), system.flowEdges(), system.blockFlows(),
                system.dataEdges(), system.parameters(), system.outputs());
    }

    public List<RenderSpec> specs() {
        return specs;
    }

    public RenderSpec spec() {
        return specs.getFirst();
    }

    public void setParameter(String nodeId, String propertyId, String value) {
        overrides.computeIfAbsent(nodeId, unused -> new HashMap<>()).put(propertyId, value);
        dirty = true;
    }

    public void resetLiveParams() {
        liveParams.clear();
        if (systemSimulator != null) systemSimulator.resetLiveParams();
        else Objects.requireNonNull(simulator).resetLiveParams();
    }

    public void setSpawnLimit(int limit) {
        spawnLimit = limit;
        buffer().setSpawnLimit(limit);
    }

    public void setLiveParam(String parameterId, Value value) {
        liveParams.put(parameterId, value);
        if (systemSimulator != null) {
            systemSimulator.setLiveParam(parameterId, value);
        } else {
            Objects.requireNonNull(simulator).setLiveParam(parameterId, value);
        }
    }

    public @Nullable Value liveParam(String parameterId) {
        return liveParams.get(parameterId);
    }

    public float floatParameter(String id, float fallback) {
        Value value = liveParams.get(id);
        if (value == null) {
            for (var parameter : parameters) {
                if (parameter.id().equals(id)) {
                    value = parameter.defaultValue();
                    break;
                }
            }
        }
        if (value == null) return fallback;
        float result = switch (value.type()) {
            case FLOAT -> value.asFloat();
            case INT -> value.asInt();
            case TIME -> ((Value.TimeVal) value).seconds();
            default -> fallback;
        };
        return Float.isFinite(result) ? result : fallback;
    }

    public void setSurfaceProjector(String name, SurfaceProjector surface) {
        if (systemSimulator != null) systemSimulator.setSurfaceProjector(name, surface);
    }

    public void setOcclusionSampler(String name, SurfaceOcclusionSampler sampler) {
        if (systemSimulator != null) systemSimulator.setOcclusionSampler(name, sampler);
    }

    public void setSurfaceSampler(String name, SurfaceSampler sampler) {
        if (systemSimulator != null) systemSimulator.setSurfaceSampler(name, sampler);
    }

    public void setArcSource(String name, EffectCurveSource source) {
        if (systemSimulator != null) systemSimulator.setArcSource(name, source);
    }

    public void setInstanceGeometrySource(EffectInstanceGeometrySource source) {
        instanceGeometrySource = source;
        if (instanceGeometry == null) {
            instanceGeometry = new InstanceGeometryBuffer();
        }
    }

    public @Nullable InstanceGeometryBuffer instanceGeometry() {
        return instanceGeometry;
    }

    public void setBlockGeometrySource(EffectBlockGeometrySource source) {
        blockGeometrySource = source;
        if (blockGeometry == null) {
            blockGeometry = new BlockGeometryBuffer();
        }
    }

    public @Nullable BlockGeometryBuffer blockGeometry() {
        return blockGeometry;
    }

    public @Nullable BlockGeometryFrame blockGeometryFrame() {
        return blockGeometry == null ? null : blockGeometry.frame();
    }

    public void sampleBlockGeometry(long frameId) {
        if (blockFrameId == frameId || blockGeometry == null || blockGeometrySource == null) return;
        blockFrameId = frameId;
        blockGeometry.setFrame(blockGeometrySource.sample(simTimeSeconds));
    }

    public void tick(float dt) {
        tick(dt, --standaloneFrame);
    }

    public void tick(float dt, long frameId) {
        if (dirty) {
            rebuild();
        }
        if (systemSimulator != null) {
            systemSimulator.step(dt);
        } else {
            Objects.requireNonNull(simulator).step(dt);
        }
        simTimeSeconds += dt;
        if (instanceGeometry != null && instanceGeometrySource != null) {
            instanceGeometry.setFrame(instanceGeometrySource.sample(simTimeSeconds));
        }
        sampleBlockGeometry(frameId);
    }

    public ParticleBuffer buffer() {
        return systemSimulator != null ? systemSimulator.buffer() : Objects.requireNonNull(simulator).buffer();
    }

    public @Nullable CurveBuffer arcBuffer() {
        return systemSimulator != null ? systemSimulator.arcBuffer() : null;
    }

    public void render(GpuTextureView target, @Nullable GpuTextureView depth, GraphCamera camera) {
        render(target, depth, camera, null, true, WorldTransform.identity(), false);
    }

    public void render(GpuTextureView target, @Nullable GpuTextureView depth, GraphCamera camera,
                       @Nullable VfxGraphRenderer sharedRenderer, boolean clear, WorldTransform transform) {
        render(target, depth, camera, sharedRenderer, clear, transform, false);
    }

    public void render(GpuTextureView target, @Nullable GpuTextureView depth, GraphCamera camera,
                       @Nullable VfxGraphRenderer sharedRenderer, boolean clear, WorldTransform transform, boolean bloomPass) {
        if (dirty) {
            rebuild();
        }
        var renderer = sharedRenderer != null ? sharedRenderer : this.renderer;
        if (renderer == null) {
            renderer = new VfxGraphRenderer();
            this.renderer = renderer;
        }
        var buffer = systemSimulator != null ? systemSimulator.buffer() : Objects.requireNonNull(simulator).buffer();
        renderer.setArcBuffer(arcBuffer());
        renderer.setInstanceGeometry(instanceGeometry);
        renderer.setBlockGeometry(blockGeometry);
        try {
            renderer.render(target, depth, buffer, camera, clear, specs, transform, bloomPass);
        } finally {
            renderer.clearGeometry();
        }
    }

    private void rebuild() {
        rebuildPlan.run();
        buffer().setSpawnLimit(spawnLimit);
        if (systemSimulator != null) liveParams.forEach(systemSimulator::setLiveParam);
        else liveParams.forEach(Objects.requireNonNull(simulator)::setLiveParam);
        simTimeSeconds = 0;
        dirty = false;
    }

    @Override
    public void close() {
        if (systemSimulator != null) systemSimulator.clearSources();
        instanceGeometrySource = null;
        blockGeometrySource = null;
        instanceGeometry = null;
        blockGeometry = null;
        var owned = renderer;
        renderer = null;
        if (owned != null) owned.close();
    }
}
