package org.academy.api.client.render.vfxgraph.sim;

import org.academy.api.client.render.graph.model.Edge;
import org.academy.api.client.render.graph.model.GraphParameter;
import org.academy.api.client.render.graph.type.Curve;
import org.academy.api.client.render.graph.type.Gradient;
import org.academy.api.client.render.graph.type.Value;
import org.academy.api.client.render.graph.type.ValueType;
import org.academy.api.client.render.vfxgraph.arc.*;
import org.academy.api.client.render.vfxgraph.model.VfxContext;
import org.academy.api.client.render.vfxgraph.model.VfxContextType;
import org.academy.api.client.render.vfxgraph.model.VfxOperatorNode;
import org.academy.api.client.render.vfxgraph.model.VfxSystem;
import org.academy.api.client.render.vfxgraph.nodes.PortValueSource;
import org.academy.api.client.render.vfxgraph.nodes.VfxBlockRegistry;
import org.academy.api.client.render.vfxgraph.operator.OperatorContext;
import org.academy.api.client.render.vfxgraph.operator.VfxOperator;
import org.academy.api.client.render.vfxgraph.operator.VfxOperatorRegistry;
import org.academy.api.client.render.vfxgraph.shape.SurfaceProjector;
import org.academy.api.client.render.vfxgraph.shape.SurfaceSampler;
import org.academy.api.client.render.vfxgraph.shape.SurfaceOcclusionSampler;

import java.util.*;

/**
 * 容器 VFX 模拟器（M24–M25）：按 Context 阶段 + flow 边批次驱动共享 [ParticleBuffer]；
 * 数据边（算子→块）经 [VfxOperator] 求值驱动块输入端口。
 *
 * <p><b>批次语义</b>：spawn context 的块批量生成粒子并 {@code emitBatch} 记录本帧新粒子批次；
 * 执行器按 flow 边把上游 spawn context 的批次注入下游 init context（{@code SimContext.incomingBatches}）；
 * init 块只处理传入批次——**多 spawn 独立 init 互不干扰**，替代旧 {@code spawnStart} 单点耦合。</p>
 *
 * <p><b>数据流（M25）</b>：构造时按 {@code system.dataEdges()} 构建算子求值 DAG（算子 id →
 * {@link VfxOperator}，含算子间输入连接）；每个块构建 {[blockId, portId] → VfxOperator} 端口值源，
 * 块内读取端口时求值（attr-read 逐粒子）。算子图环检测抛 {@link IllegalStateException}。</p>
 */
public final class VfxSystemSimulator {
    private final ParticleBuffer buffer = new ParticleBuffer();
    private final ArcBuffer arcBuffer = new ArcBuffer();
    private final CurveStripBuffer stripBuffer = buffer.strips();
    private final TrailSampler trails = new TrailSampler();

    public CurveStripBuffer stripBuffer() { return stripBuffer; }
    private final SurfaceConstraint surfaceConstraint = new SurfaceConstraint();
    private float arcDriftSpeed = 1.5f;
    private float arcNoiseStrength = 0.27f;
    private final List<Spawn> spawns = new ArrayList<>();
    private final List<Initialize> initializers = new ArrayList<>();
    private final List<SimNode> updates = new ArrayList<>();
    private final List<SimNode> outputs = new ArrayList<>();
    private final List<SpawnBatch> incoming = new ArrayList<>();
    private final Map<String, Value> defaults = new HashMap<>();
    private final Map<String, Value> liveParams = new LinkedHashMap<>();
    private final Map<String, Curve> curves = new LinkedHashMap<>();
    private final Map<String, Gradient> gradients = new LinkedHashMap<>();
    private final Random random;
    private float time;
    private final Map<String, SurfaceProjector> surfaces = new HashMap<>();
    private final Map<String, EffectArcSource> arcSources = new HashMap<>();

    private final Map<String, SurfaceSampler> samplers = new HashMap<>();
    public void setSurfaceSampler(String name, SurfaceSampler sampler) { samplers.put(name, Objects.requireNonNull(sampler)); }
    private final Map<String, SurfaceOcclusionSampler> occlusionSamplers = new HashMap<>();
    public void setSurfaceOcclusionSampler(String name, SurfaceOcclusionSampler sampler) {
        occlusionSamplers.put(name, Objects.requireNonNull(sampler));
    }

    public void setArcSource(String name, EffectArcSource source) {
        arcSources.put(name, Objects.requireNonNull(source));
    }

    public void setSurfaceProjector(String name, SurfaceProjector surface) {
        surfaces.put(name, Objects.requireNonNull(surface));
    }

    private record Spawn(SimNode node, List<SpawnBatch> batches) {
    }

    private record Initialize(SimNode node, List<Spawn> sources) {
    }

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
    }

    /**
     * 无算子注册的缺省构造（M24 兼容：数据边恒无绑定）。
     */
    public VfxSystemSimulator(VfxSystem system, VfxBlockRegistry blockRegistry, long seed, List<GraphParameter> parameters) {
        this(system, blockRegistry, new VfxOperatorRegistry(), seed, parameters);
    }

    /**
     * 注入存活参数（不重建模拟器，M15-04）。
     */
    public void setLiveParam(String parameterId, Value value) {
        liveParams.put(parameterId, value);
    }

    public void resetLiveParams() {
        liveParams.clear();
        liveParams.putAll(defaults);
    }

    public void transferSourcesTo(VfxSystemSimulator next) {
        next.surfaces.putAll(surfaces);
        next.occlusionSamplers.putAll(occlusionSamplers);
        next.samplers.putAll(samplers);
        next.arcSources.putAll(arcSources);
    }

    public void clearSources() {
        surfaces.clear();
        samplers.clear();
        occlusionSamplers.clear();
        arcSources.clear();
    }

    public void step(float dt) {
        stripBuffer.clear();
        var ctx = new SimContext(dt, time, random, curves, gradients, liveParams, arcBuffer);
        ctx.setStrips(stripBuffer);
        ctx.setSurfaces(surfaces);
        ctx.setSamplers(samplers);
        ctx.setOcclusionSamplers(occlusionSamplers);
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

        // 电弧：复刻 Blender 每帧从基线几何求值——弧拱重采样（Set Handle Positions + Resample，
        // 随 age 成长）+ 噪声位移 + 端点表面吸附 + 火花粒子速度/重力积分，然后老化。
        if (arcBuffer.count() > 0) {
            for (var i = 0; i < arcBuffer.count(); i++) {
                var arc = arcBuffer.arc(i);
                // 火花粒子：位置 += 速度×dt，速度 += 重力×dt（Blender Simulation Input.001 速度积分，
                // 重力 Combine XYZ(0,0,重力G)）。迷你管整体平移，方向保持速度方向。
                if (arc.sparkVelocity() != null) {
                    var v = arc.sparkVelocity();
                    float gx = 0f, gy = 0f, gz = -0.9f;
                    var vx = v[0] + gx * dt;
                    var vy = v[1] + gy * dt;
                    var vz = v[2] + gz * dt;
                    v[0] = vx;
                    v[1] = vy;
                    v[2] = vz;
                    var len = (float) Math.sqrt(vx * vx + vy * vy + vz * vz);
                    var ux = len < 1e-6f ? 0f : vx / len;
                    var uy = len < 1e-6f ? 1f : vy / len;
                    var uz = len < 1e-6f ? 0f : vz / len;
                    // 迷你管当前半长（按原两点距离）
                    var half = arc.size() >= 2 ? 0.5f * dist(arc) : 0f;
                    var cx = (arc.x(0) + arc.x(arc.size() - 1)) * 0.5f;
                    var cy = (arc.y(0) + arc.y(arc.size() - 1)) * 0.5f;
                    var cz = (arc.z(0) + arc.z(arc.size() - 1)) * 0.5f;
                    cx += vx * dt;
                    cy += vy * dt;
                    cz += vz * dt;
                    arc.setPoint(0, cx - ux * half, cy - uy * half, cz - uz * half);
                    arc.setPoint(arc.size() - 1, cx + ux * half, cy + uy * half, cz + uz * half);
                    continue;
                }
                // Blender 每帧从 Curve Line 基线重新求值：Set Spline Type(Bezier) +
                // Set Handle Positions(控制柄随 age 成长) + Resample(12)。仅 Blender 弧（有 archBase）执行。
                if (arc.hasArchBase()) {
                    // 仿真区爬行（Blender 仿真区 Set Position）：弧基座沿切平面随机滑移累积，
                    // 端点随后被 SurfaceConstraint 吸附拉回表面（复刻「电弧群游走」观感）。
                    wanderArcBase(arc, random);
                    CurveGenerator.sampleSurfaceArch(arc);
                }
                var strength = arc.hasNoiseStrength() ? arc.noiseStrength() : arcNoiseStrength;
                if (strength > 1e-6f) {
                    final float arcNoiseScale = 2.0f;
                    final long arcNoiseSeed = 42L;
                    // 每弧独立噪声种子（Blender 唯一ID 子组：Index×100+SceneTime×100 → 每弧/每帧稳定唯一 ID），
                    // 否则全部电弧共用同一噪声场 → 一起同向形变/同飘，观感"都长一个样"。
                    NoiseAnimator.animate(arc, time, arcDriftSpeed, strength, arcNoiseScale,
                            arcNoiseSeed + arc.seed() * 7919L);
                }
                if (arc.hasSurface()) {
                    surfaceConstraint.constrain(arc);
                }
            }
        }
        arcBuffer.advance(dt, random);
        time += dt;
    }

    public ParticleBuffer buffer() {
        return buffer;
    }

    public ArcBuffer arcBuffer() {
        return arcBuffer;
    }

    public float time() {
        return time;
    }

    /**
     * 设置累计时间（loop 重启时延续时间戳，避免 time 归零导致 UI 冻结，M28b）。
     */
    public void setTime(float time) {
        this.time = time;
    }

    // ---- 计划构建 ----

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
                operatorInputs.computeIfAbsent(to.nodeId(), _ -> new LinkedHashMap<>()).put(to.portId(), edge.from());
            } else {
                blockPortInputs.computeIfAbsent(to.nodeId(), _ -> new LinkedHashMap<>()).put(to.portId(), edge.from());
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
                        byContext.computeIfAbsent(contextId, _ -> new ArrayList<>()).add(spawn);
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

    private static float floatProp(Map<String, String> props, String key, float fallback) {
        var v = props.getOrDefault(key, "").trim();
        try {
            return v.isEmpty() ? fallback : Float.parseFloat(v);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static float dist(ArcCurve arc) {
        var dx = arc.x(1) - arc.x(0);
        var dy = arc.y(1) - arc.y(0);
        var dz = arc.z(1) - arc.z(0);
        return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * M30 仿真区爬行（复刻 Blender 仿真区 {@code Set Position}）：
     * 弧基座沿表面切平面随机滑移，偏移累积到 {@link ArcCurve#accumulateWander}。
     * 偏移 = {@code cross(normalize(Random[±1]³), 表面法线) × Random[0.01..0.03] × 游离速度}。
     * 端点随后被表面吸附拉回（复刻 Set Position.002），形成「电弧群游走/爬行」。
     */
    private void wanderArcBase(ArcCurve arc, Random random) {
        float nx = arc.archNx(), ny = arc.archNy(), nz = arc.archNz();
        var rl = 0f;
        float rx = 0f, ry = 0f, rz = 0f;
        for (var guard = 0; guard < 4; guard++) {
            rx = random.nextFloat() * 2f - 1f;
            ry = random.nextFloat() * 2f - 1f;
            rz = random.nextFloat() * 2f - 1f;
            rl = (float) Math.sqrt(rx * rx + ry * ry + rz * rz);
            if (rl > 1e-6f) break;
        }
        if (rl < 1e-6f) return;
        rx /= rl;
        ry /= rl;
        rz /= rl;
        // cross(r, normal) → 切平面方向
        var cx = ry * nz - rz * ny;
        var cy = rz * nx - rx * nz;
        var cz = rx * ny - ry * nx;
        var cl = (float) Math.sqrt(cx * cx + cy * cy + cz * cz);
        if (cl < 1e-6f) return;
        cx /= cl;
        cy /= cl;
        cz /= cl;
        // Random[0.01..0.03] × 游离速度
        var step = (0.01f + 0.02f * random.nextFloat())
                * (arc.hasDriftSpeed() ? arc.driftSpeed() : arcDriftSpeed);
        arc.accumulateWander(cx * step, cy * step, cz * step);
    }
}
