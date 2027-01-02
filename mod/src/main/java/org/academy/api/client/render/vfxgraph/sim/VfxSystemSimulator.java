package org.academy.api.client.render.vfxgraph.sim;

import org.academy.api.client.render.graph.model.Edge;
import org.academy.api.client.render.graph.model.GraphParameter;
import org.academy.api.client.render.graph.type.Curve;
import org.academy.api.client.render.graph.type.Gradient;
import org.academy.api.client.render.graph.type.Value;
import org.academy.api.client.render.graph.type.ValueType;
import org.academy.api.client.render.vfxgraph.curve.CurveBuffer;
import org.academy.api.client.render.vfxgraph.curve.EffectCurveSource;
import org.academy.api.client.render.vfxgraph.model.VfxContext;
import org.academy.api.client.render.vfxgraph.model.VfxContextType;
import org.academy.api.client.render.vfxgraph.model.VfxOperatorNode;
import org.academy.api.client.render.vfxgraph.model.VfxSystem;
import org.academy.api.client.render.vfxgraph.nodes.PortValueSource;
import org.academy.api.client.render.vfxgraph.nodes.VfxBlockRegistry;
import org.academy.api.client.render.vfxgraph.operator.OperatorContext;
import org.academy.api.client.render.vfxgraph.operator.VfxOperator;
import org.academy.api.client.render.vfxgraph.operator.VfxOperatorRegistry;
import org.academy.api.client.render.vfxgraph.shape.SurfaceOcclusionSampler;
import org.academy.api.client.render.vfxgraph.shape.SurfaceProjector;
import org.academy.api.client.render.vfxgraph.shape.SurfaceSampler;
import java.util.*;

public final class VfxSystemSimulator {
    private final ParticleBuffer buffer = new ParticleBuffer();
    private final CurveBuffer arcBuffer = new CurveBuffer();
    private final List<Spawn> spawns = new ArrayList<>();
    private final List<Initialize> initializers = new ArrayList<>();
    private final List<SimNode> updates = new ArrayList<>();
    private final List<SimNode> outputs = new ArrayList<>();
    private final TrailSampler trails = new TrailSampler();
    private final List<SpawnBatch> incoming = new ArrayList<>();
    private final CurveSimulation.Config curveConfig;
    private final Map<String, Value> defaults = new HashMap<>();
    private final Map<String, Value> liveParams = new LinkedHashMap<>();
    private final Set<String> overriddenParams = new HashSet<>();
    private final Map<String, Curve> curves = new LinkedHashMap<>();
    private final Map<String, Gradient> gradients = new LinkedHashMap<>();
    private final Random random;
    private final Map<String, SurfaceProjector> surfaces = new HashMap<>();
    private final Map<String, EffectCurveSource> arcSources = new HashMap<>();
    private final Map<String, SurfaceOcclusionSampler> occlusionSamplers = new HashMap<>();
    private final Map<String, SurfaceSampler> samplers = new HashMap<>();
    private float arcDriftSpeed = 1.5f;
    private float arcNoiseStrength = 0.27f;
    private float time;

    public VfxSystemSimulator(VfxSystem system, VfxBlockRegistry blockRegistry,
                              VfxOperatorRegistry operatorRegistry, long seed, List<GraphParameter> parameters) {
        this.random = new Random(seed);
        for (var p : parameters) {
            defaults.put(p.id(), p.defaultValue());
            liveParams.put(p.id(), p.defaultValue());
            if (p.type() == ValueType.CURVE) {
                curves.put(p.id(), p.defaultValue().asCurve());
            } else if (p.type() == ValueType.GRADIENT) {
                gradients.put(p.id(), p.defaultValue().asGradient());
            }
        }
        buildPlan(system, blockRegistry, operatorRegistry);
        curveConfig = new CurveSimulation.Config(arcDriftSpeed, arcNoiseStrength);
    }

    public VfxSystemSimulator(VfxSystem system, VfxBlockRegistry blockRegistry, long seed, List<GraphParameter> parameters) {
        this(system, blockRegistry, new VfxOperatorRegistry(), seed, parameters);
    }

    private static float floatProp(Map<String, String> props, String key, float fallback) {
        var v = props.getOrDefault(key, "").trim();
        try {
            return v.isEmpty() ? fallback : Float.parseFloat(v);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public void transferSourcesTo(VfxSystemSimulator next) {
        next.surfaces.putAll(surfaces);
        next.occlusionSamplers.putAll(occlusionSamplers);
        next.samplers.putAll(samplers);
        next.arcSources.putAll(arcSources);
    }

    public void clearSources() {
        surfaces.clear();
        occlusionSamplers.clear();
        samplers.clear();
        arcSources.clear();
    }

    public void setOcclusionSampler(String name, SurfaceOcclusionSampler sampler) {
        occlusionSamplers.put(name, Objects.requireNonNull(sampler));
    }

    public void setSurfaceSampler(String name, SurfaceSampler sampler) {
        samplers.put(name, Objects.requireNonNull(sampler));
    }

    public void setArcSource(String name, EffectCurveSource source) {
        arcSources.put(name, Objects.requireNonNull(source));
    }

    public void setSurfaceProjector(String name, SurfaceProjector surface) {
        surfaces.put(name, Objects.requireNonNull(surface));
    }

    public void setLiveParam(String parameterId, Value value) {
        liveParams.put(parameterId, value);
        overriddenParams.add(parameterId);
    }

    public void resetLiveParams() {
        liveParams.clear();
        liveParams.putAll(defaults);
        overriddenParams.clear();
    }

    public void step(float dt) {
        var ctx = new SimContext(dt, time, random, curves, gradients, liveParams, overriddenParams, arcBuffer);
        ctx.setSurfaces(surfaces);
        buffer.strips().clear();
        ctx.setOcclusionSamplers(occlusionSamplers);
        ctx.setSamplers(samplers);
        ctx.setArcSources(arcSources);

        for (var spawn : spawns) {
            spawn.node().step(buffer, ctx);
            ctx.drainEmittedBatches(spawn.batches());
        }
        for (var init : initializers) {
            incoming.clear();
            for (var source : init.sources()) {
                if (!source.batches().isEmpty()) incoming.addAll(source.batches());
            }
            ctx.setIncomingBatches(incoming);
            init.node().step(buffer, ctx);
        }
        ctx.setIncomingBatches(List.of());
        for (var update : updates) update.step(buffer, ctx);
        for (var output : outputs) output.step(buffer, ctx);
        trails.step(buffer, ctx);
        CurveSimulations.get().simulate(ctx, arcBuffer, curveConfig);
        arcBuffer.advance(dt, random);

        time += dt;
    }

    public ParticleBuffer buffer() {
        return buffer;
    }

    public CurveBuffer arcBuffer() {
        return arcBuffer;
    }

    public float time() {
        return time;
    }

    public void setTime(float time) {
        this.time = time;
    }

    private void buildPlan(VfxSystem system, VfxBlockRegistry blockRegistry, VfxOperatorRegistry operatorRegistry) {
        var contextsById = new LinkedHashMap<String, VfxContext>();
        var blockTypes = new HashMap<String, VfxContextType>();
        for (var ctx : system.contexts()) {
            if (contextsById.put(ctx.id(), ctx) != null)
                throw new IllegalArgumentException("Duplicate context " + ctx.id());
            for (var block : ctx.blocks()) {
                if (blockTypes.put(block.id(), ctx.type()) != null)
                    throw new IllegalArgumentException("Duplicate block " + block.id());
            }
        }

        var operators = new LinkedHashMap<String, VfxOperator>();
        var operatorInputs = new LinkedHashMap<String, Map<String, Edge.PortRef>>();
        var operatorById = new LinkedHashMap<String, VfxOperatorNode>();
        for (var node : system.operators()) {
            if (blockTypes.containsKey(node.id()) || operatorById.put(node.id(), node) != null) {
                throw new IllegalArgumentException("Duplicate node " + node.id());
            }
        }
        var blockPortInputs = new LinkedHashMap<String, Map<String, Edge.PortRef>>();
        for (var edge : system.dataEdges()) {
            var to = edge.to();
            if (!operatorById.containsKey(edge.from().nodeId())
                    || (!operatorById.containsKey(to.nodeId()) && !blockTypes.containsKey(to.nodeId()))) {
                throw new IllegalArgumentException("Invalid data edge " + edge);
            }
            if (operatorById.containsKey(to.nodeId())) {
                operatorInputs.computeIfAbsent(to.nodeId(), unused -> new LinkedHashMap<>()).put(to.portId(), edge.from());
            } else {
                blockPortInputs.computeIfAbsent(to.nodeId(), unused -> new LinkedHashMap<>()).put(to.portId(), edge.from());
            }
        }

        var building = new HashSet<String>();
        for (var opId : operatorById.keySet()) {
            buildOperator(opId, operatorById, operatorInputs, operators, building, operatorRegistry);
        }

        var inDegree = new LinkedHashMap<String, Integer>();
        var adjacency = new HashMap<String, List<String>>();
        for (var id : contextsById.keySet()) {
            inDegree.put(id, 0);
            adjacency.put(id, new ArrayList<>());
        }
        for (var edge : system.flowEdges()) {
            var from = edge.fromContextId();
            var to = edge.toContextId();
            if (!adjacency.containsKey(from) || !adjacency.containsKey(to)) {
                throw new IllegalArgumentException("Invalid context flow " + edge);
            }
            adjacency.get(from).add(to);
            inDegree.merge(to, 1, Integer::sum);
        }
        var queue = new ArrayDeque<String>();
        for (var entry : inDegree.entrySet()) {
            if (entry.getValue() == 0) queue.add(entry.getKey());
        }
        List<String> topoOrder = new ArrayList<>();
        while (!queue.isEmpty()) {
            var id = queue.poll();
            topoOrder.add(id);
            for (var next : adjacency.get(id)) {
                if (inDegree.merge(next, -1, Integer::sum) == 0) queue.add(next);
            }
        }

        if (topoOrder.size() != contextsById.size())
            throw new IllegalArgumentException("Context cycle in " + system.id());
        for (var edge : system.blockFlows()) {
            if (blockTypes.get(edge.fromBlockId()) != VfxContextType.SPAWN
                    || blockTypes.get(edge.toBlockId()) != VfxContextType.INITIALIZE) {
                throw new IllegalArgumentException("Invalid spawn flow " + edge);
            }
        }

        var byBlock = new HashMap<String, Spawn>();
        var byContext = new HashMap<String, List<Spawn>>();
        for (var contextId : topoOrder) {
            var ctx = contextsById.get(contextId);
            for (var block : ctx.blocks()) {
                var factory = blockRegistry.find(block.type());
                if (factory == null) {
                    throw new IllegalStateException("Unknown VFX block " + block.id() + " of type " + block.type());
                }
                var ports = blockPortSource(blockPortInputs.getOrDefault(block.id(), Map.of()), operators);
                var node = factory.create(block, ports);
                switch (ctx.type()) {
                    case SPAWN -> {
                        var spawn = new Spawn(node, new ArrayList<>());
                        spawns.add(spawn);
                        byBlock.put(block.id(), spawn);
                        byContext.computeIfAbsent(contextId, unused -> new ArrayList<>()).add(spawn);
                    }
                    case INITIALIZE -> initializers.add(new Initialize(node, new ArrayList<>()));
                    case UPDATE -> updates.add(node);
                    case OUTPUT -> {
                        if (node instanceof TrailSampler sampler) trails.include(sampler);
                        else outputs.add(node);
                        if ("vfx.block.output_arc".equals(block.type())) {
                            arcDriftSpeed = floatProp(block.properties(), "drift_speed", arcDriftSpeed);
                            arcNoiseStrength = floatProp(block.properties(), "noise_strength", arcNoiseStrength);
                        }
                    }
                }
            }
        }
        int index = 0;
        for (var id : topoOrder) {
            var context = contextsById.get(id);
            if (context.type() != VfxContextType.INITIALIZE) continue;
            for (var block : context.blocks()) {
                var sources = initializers.get(index++).sources();
                if (system.blockFlows().isEmpty()) {
                    for (var edge : system.flowEdges()) {
                        if (edge.toContextId().equals(id))
                            sources.addAll(byContext.getOrDefault(edge.fromContextId(), List.of()));
                    }
                } else {
                    for (var edge : system.blockFlows()) {
                        if (edge.toBlockId().equals(block.id())) sources.add(byBlock.get(edge.fromBlockId()));
                    }
                }
            }
        }
    }

    private void buildOperator(String opId, Map<String, VfxOperatorNode> operatorById,
                               Map<String, Map<String, Edge.PortRef>> operatorInputs,
                               Map<String, VfxOperator> out, Set<String> building,
                               VfxOperatorRegistry registry) {
        if (out.containsKey(opId)) return;
        if (!building.add(opId)) {
            throw new IllegalStateException("operator cycle detected involving: " + opId);
        }
        var node = operatorById.get(opId);
        var factory = registry.find(node.type());
        if (factory == null) {
            throw new IllegalStateException("no VFX operator factory for: " + node.type());
        }
        var inputs = new LinkedHashMap<String, VfxOperator>();
        for (var entry : operatorInputs.getOrDefault(opId, Map.of()).entrySet()) {
            var from = entry.getValue();
            var upstream = out.get(from.nodeId());
            if (upstream == null) {
                buildOperator(from.nodeId(), operatorById, operatorInputs, out, building, registry);
                upstream = out.get(from.nodeId());
            }
            inputs.put(entry.getKey(), upstream);
        }
        out.put(opId, factory.create(node, inputs));
        building.remove(opId);
    }

    private PortValueSource blockPortSource(Map<String, Edge.PortRef> portInputs,
                                            Map<String, VfxOperator> operators) {
        if (portInputs.isEmpty()) {
            return PortValueSource.none();
        }
        var resolved = new LinkedHashMap<String, VfxOperator>();
        for (var entry : portInputs.entrySet()) {
            var op = operators.get(entry.getValue().nodeId());
            if (op != null) {
                resolved.put(entry.getKey(), op);
            }
        }
        if (resolved.isEmpty()) {
            return PortValueSource.none();
        }
        return (portId, particleIndex, buffer, ctx) -> {
            var op = resolved.get(portId);
            if (op == null) return null;
            return op.eval(new OperatorContext(buffer, particleIndex, ctx));
        };
    }

    private record Spawn(SimNode node, List<SpawnBatch> batches) {
    }

    private record Initialize(SimNode node, List<Spawn> sources) {
    }
}
