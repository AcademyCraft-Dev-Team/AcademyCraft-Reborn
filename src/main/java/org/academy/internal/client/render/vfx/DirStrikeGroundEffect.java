package org.academy.internal.client.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.ARGB;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.model.quad.BakedNormals;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.compatibility.IrisIntegration;
import org.academy.api.client.render.vfx.Vfx;
import org.academy.api.client.render.vfx.VfxFrameContext;
import org.academy.api.client.render.vfx.VfxSink;
import org.academy.internal.client.time.TemporalEffectHistory;
import org.academy.internal.client.time.TemporalPresentationClock;
import org.academy.internal.client.time.TemporalReplayClient;
import org.academy.internal.client.time.TemporalSpatialPresentation;
import org.academy.internal.common.network.TemporalVisualFields;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import org.lwjgl.BufferUtils;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class DirStrikeGroundEffect implements Vfx {
    private static final int MIN_Y_OFFSET = -3;
    private static final int MAX_Y_OFFSET = 5;
    private static final int MAX_GROUND_BLOCKS = 128;
    private static final int MAX_AIRBORNE_BLOCKS = 1024;
    private static final int MAX_ACTIVE_TIMELINES = 4;
    private static final int MAX_ACTIVE_BLOCKS = 2048;
    private static final int BASE_DURATION = 18;
    private static final int GROUND_HOLD_TICKS = 20;
    private static final int AIRBORNE_HOLD_TICKS = 60;
    private static final float BASE_PEAK = 0.38f;
    private static final float RISE_TICKS = 6.0f;
    private static final float DEG_TO_RAD = (float) (Mth.PI / 180.0);
    private static final double GROUND_SECTOR_COS = Mth.cos((45.0) * Mth.DEG_TO_RAD);
    private static final double MAX_RENDER_DISTANCE_SQR = 128.0 * 128.0;
    private static final int INITIAL_VERTICES = 65536;
    private static final List<Timeline> ACTIVE = new ArrayList<>();
    private static final TemporalEffectHistory.Projection<GroundFrame> HISTORY =
            new TemporalEffectHistory.Projection<>(12L << 20, 64L << 10);

    private ByteBuffer vertexData = BufferUtils.createByteBuffer(INITIAL_VERTICES * DirStrikeGroundData.VERTEX_STRIDE);

    public static void spawn(
            Vec3 center,
            BlockPos origin,
            int radius,
            boolean airborne,
            float lookX,
            float lookZ,
            long seed
    ) {
        var minecraft = Minecraft.getInstance();
        var level = minecraft.level;
        if (level == null || center == null || origin == null || radius <= 0) return;

        var modelRenderer = new ModelBlockRenderer(
                minecraft.options.ambientOcclusion().get(), false, minecraft.getBlockColors());
        var modelSet = minecraft.getModelManager().getBlockStateModelSet();
        var cutoutLeaves = minecraft.options.cutoutLeaves().get();
        var samples = sampleSurface(
                level,
                center,
                origin,
                Math.min(radius, 32),
                airborne,
                normalizedLook(lookX, lookZ),
                seed,
                modelRenderer,
                modelSet,
                cutoutLeaves
        );
        if (samples.isEmpty()) return;

        var endTick = samples.stream().mapToDouble(BlockSample::timelineEndTick).max().orElse(1.0);
        var timeline = new Timeline(
                level,
                center,
                TemporalPresentationClock.frameNanos(),
                samples,
                endTick,
                samplesHaveLayer(samples, ChunkSectionLayer.SOLID),
                samplesHaveLayer(samples, ChunkSectionLayer.CUTOUT),
                samplesHaveLayer(samples, ChunkSectionLayer.TRANSLUCENT)
        );
        synchronized (ACTIVE) {
            while (!ACTIVE.isEmpty() && (ACTIVE.size() >= MAX_ACTIVE_TIMELINES
                    || activeBlockCount() + samples.size() > MAX_ACTIVE_BLOCKS)) {
                ACTIVE.removeFirst();
            }
            ACTIVE.add(timeline);
        }
        spawnDebris(level, samples, seed);
    }

    @Override
    public void sample(VfxFrameContext ctx, VfxSink sink) {
        var minecraft = Minecraft.getInstance();
        var level = minecraft.level;
        if (level == null) {
            clear();
            return;
        }

        long nowNanos = TemporalPresentationClock.frameNanos();
        boolean paused = minecraft.isPaused();
        boolean hasLocalSpheres = TemporalSpatialPresentation.hasLocalSpheres(level);
        boolean recording = TemporalReplayClient.active();
        var timelines = new ArrayList<GroundFrame>(MAX_ACTIVE_TIMELINES);
        synchronized (ACTIVE) {
            for (var timeline : ACTIVE) {
                if (timeline.level != level) continue;
                double realDt = TemporalPresentationClock.sampleRealDeltaSeconds(timeline.lastNanos, nowNanos, paused);
                timeline.lastNanos = nowNanos;
                if (realDt > 0.0D) {
                    if (!hasLocalSpheres) {
                        double dtTicks = TemporalPresentationClock.spatialDeltaTicks(
                                level,
                                TemporalVisualFields.BLOCK_ENTITY,
                                timeline.center.x,
                                timeline.center.y,
                                timeline.center.z,
                                realDt
                        );
                        if (dtTicks > 0.0D) {
                            for (int i = 0; i < timeline.sampleAges.length; i++) {
                                timeline.sampleAges[i] += dtTicks;
                            }
                        }
                    } else {
                        for (int i = 0; i < timeline.sampleAges.length; i++) {
                            var pos = timeline.samples.get(i).position();
                            timeline.sampleAges[i] += TemporalPresentationClock.spatialDeltaTicks(
                                    level,
                                    TemporalVisualFields.BLOCK_ENTITY,
                                    pos.getX() + 0.5,
                                    pos.getY() + 0.5,
                                    pos.getZ() + 0.5,
                                    realDt
                            );
                        }
                    }
                }
            }
            ACTIVE.removeIf(timeline -> timeline.level != level || timeline.isFinished());
            for (var timeline : ACTIVE) {
                if (!recording || HISTORY.live(timeline.center, 128L + 8L * timeline.sampleAges.length,
                        timeline.geometry, timeline.frame::snapshot)) {
                    timelines.add(timeline.frame);
                }
            }
        }
        if (recording) HISTORY.replay(ctx.partialTick(), timelines::add);
        if (timelines.isEmpty()) return;

        var requiredVertices = countLayerVertices(timelines);
        if (requiredVertices == 0) return;
        ensureCapacity(requiredVertices);
        vertexData.clear();
        var shaderPackInUse = IrisIntegration.isShaderPackInUse();
        for (var layer : ChunkSectionLayer.values()) {
            var start = vertexData.position();
            var vertexCount = renderLayer(vertexData, timelines, layer, shaderPackInUse);
            if (vertexCount == 0) continue;
            var end = vertexData.position();
            var layerVertices = vertexData.duplicate();
            layerVertices.position(start).limit(end);
            sink.push(new DirStrikeGroundData(
                    layerVertices.slice().order(vertexData.order()),
                    vertexCount,
                    layer
            ));
        }
    }

    private void ensureCapacity(int requiredVertices) {
        var requiredBytes = (long) requiredVertices * DirStrikeGroundData.VERTEX_STRIDE;
        if (vertexData.capacity() >= requiredBytes) return;
        var newCapacity = Math.max(requiredVertices,
                (int) (vertexData.capacity() / DirStrikeGroundData.VERTEX_STRIDE) * 2);
        vertexData = BufferUtils.createByteBuffer(Math.toIntExact((long) newCapacity * DirStrikeGroundData.VERTEX_STRIDE));
    }

    private static int countLayerVertices(List<GroundFrame> timelines) {
        var count = 0;
        for (var timeline : timelines) {
            for (int i = 0; i < timeline.samples.size(); i++) {
                var sample = timeline.samples.get(i);
                var mesh = sample.mesh;
                if (mesh.isEmpty()) continue;
                var activeTick = (float) (timeline.sampleAges[i] - sample.delay);
                if (activeTick < 0.0f || activeTick > sample.localEndTick()) continue;
                var amount = motion(activeTick, sample.duration, sample.holdTicks);
                if (amount <= 0.001f) continue;
                count += mesh.vertexCount();
            }
        }
        return count;
    }

    @Override
    public boolean isAlive() {
        return true;
    }

    static float motion(float activeTick, int duration, int holdTicks) {
        var riseTicks = Math.clamp(duration * 0.45f, 2.0f, RISE_TICKS);
        var fallTicks = Math.max(6.0f, duration - riseTicks);
        if (activeTick <= riseTicks) {
            var rise = Mth.clamp(activeTick / riseTicks, 0.0f, 1.0f);
            var inverse = 1.0f - rise;
            return 1.0f - inverse * inverse * inverse;
        }
        if (activeTick <= riseTicks + holdTicks) return 1.0f;
        var fall = Mth.clamp((activeTick - riseTicks - holdTicks) / fallTicks, 0.0f, 1.0f);
        return 1.0f - fall * fall;
    }

    private static int renderLayer(ByteBuffer vertexData, List<GroundFrame> timelines,
                                   ChunkSectionLayer layer, boolean transformNormals) {
        var poseStack = new PoseStack();
        var rotation = new Quaternionf();
        var transformedPosition = new Vector3f();
        var vertexCount = 0;

        for (var timeline : timelines) {
            if (!timeline.hasLayer(layer)) continue;
            for (int i = 0; i < timeline.samples.size(); i++) {
                var sample = timeline.samples.get(i);
                var mesh = sample.mesh;
                var vertices = mesh.vertices(layer);
                if (vertices.isEmpty()) continue;
                var activeTick = (float) (timeline.sampleAges[i] - sample.delay);
                if (activeTick < 0.0f || activeTick > sample.localEndTick()) continue;
                var amount = motion(activeTick, sample.duration, sample.holdTicks);
                if (amount <= 0.001f) continue;

                poseStack.pushPose();
                poseStack.translate(
                        sample.position.getX() + 0.5,
                        sample.position.getY(),
                        sample.position.getZ() + 0.5
                );
                poseStack.translate(
                        0.0,
                        amount * sample.peakHeight * 1.12f + 0.03f + amount * sample.cornerLift,
                        0.0
                );
                poseStack.mulPose(rotation.rotationY(sample.yRotRadians));
                poseStack.translate(0.0, 0.0, amount * 0.1f);
                poseStack.mulPose(rotation.rotationX(-amount * 12.0f * DEG_TO_RAD));
                poseStack.mulPose(rotation.rotationZ(amount * 4.2f * DEG_TO_RAD));
                poseStack.mulPose(rotation.rotationX(amount * sample.cornerPitchRadians));
                poseStack.mulPose(rotation.rotationZ(amount * sample.cornerRollRadians));
                poseStack.scale(0.98f, 0.98f, 0.98f);
                poseStack.translate(-0.5, 0.0, -0.5);
                var count = putVertices(
                        poseStack.last(), vertexData, vertices, transformedPosition, transformNormals);
                vertexCount += count;
                poseStack.popPose();
            }
        }
        return vertexCount;
    }

    private static int putVertices(PoseStack.Pose pose, ByteBuffer target,
                                   List<CachedVertex> vertices, Vector3f position,
                                   boolean transformNormals) {
        var positionMatrix = pose.pose();
        var normal = transformNormals ? new Vector3f() : null;
        var count = 0;
        for (var vertex : vertices) {
            positionMatrix.transformPosition(vertex.x, vertex.y, vertex.z, position);
            var r = (float) ARGB.red(vertex.color) / 255.0f;
            var g = (float) ARGB.green(vertex.color) / 255.0f;
            var b = (float) ARGB.blue(vertex.color) / 255.0f;
            var a = (float) ARGB.alpha(vertex.color) / 255.0f;
            target.putFloat(position.x);
            target.putFloat(position.y);
            target.putFloat(position.z);
            target.putFloat(vertex.u).putFloat(vertex.v);
            target.putFloat(r).putFloat(g).putFloat(b).putFloat(a);
            target.putShort(DirStrikeGroundData.packedBlockCoordinate(vertex.light));
            target.putShort(DirStrikeGroundData.packedSkyCoordinate(vertex.light));
            if (normal == null) {
                target.putInt(0);
            } else {
                pose.transformNormal(vertex.normalX, vertex.normalY, vertex.normalZ, normal).normalize();
                target.put(DirStrikeGroundData.packNormal(normal.x));
                target.put(DirStrikeGroundData.packNormal(normal.y));
                target.put(DirStrikeGroundData.packNormal(normal.z));
                target.put((byte) 0);
            }
            count++;
        }
        return count;
    }

    private static List<BlockSample> sampleSurface(
            ClientLevel level,
            Vec3 center,
            BlockPos origin,
            int radius,
            boolean airborne,
            Vec3 look,
            long seed,
            ModelBlockRenderer modelRenderer,
            BlockStateModelSet modelSet,
            boolean cutoutLeaves
    ) {
        var candidates = new ArrayList<BlockPos>();
        for (var xOffset = -radius; xOffset <= radius; xOffset++) {
            for (var zOffset = -radius; zOffset <= radius; zOffset++) {
                var distanceSqr = xOffset * xOffset + zOffset * zOffset;
                if (distanceSqr > radius * radius
                        || !airborne && !insideGroundSector(xOffset + 0.5, zOffset + 0.5, look)) {
                    continue;
                }
                var surface = findSurface(level, origin, xOffset, zOffset);
                if (surface != null) candidates.add(surface);
            }
        }

        var limit = airborne ? MAX_AIRBORNE_BLOCKS : MAX_GROUND_BLOCKS;
        if (candidates.size() > limit) {
            candidates.sort(Comparator.comparingLong(pos -> priority(seed, pos)));
            candidates.subList(limit, candidates.size()).clear();
        }
        candidates.sort(Comparator.comparingDouble(pos -> pos.distToCenterSqr(center)));

        var samples = new ArrayList<BlockSample>(candidates.size());
        for (var pos : candidates) {
            var state = level.getBlockState(pos);
            if (state.getRenderShape() != RenderShape.MODEL) continue;
            var mesh = bakeMesh(
                    level, pos, state, modelRenderer, modelSet, cutoutLeaves);
            if (mesh.isEmpty()) continue;

            var random = RandomSource.create(seed ^ pos.asLong());
            var distance = Mth.sqrt((float) (pos.distToCenterSqr(center)));
            var delay = Math.max(0, Mth.floor(distance * 1.1f) - 1) + random.nextInt(2);
            var duration = BASE_DURATION + random.nextInt(3);
            var peak = BASE_PEAK + random.nextFloat() * 0.2f
                    + Math.max(0.0f, 1.0f - distance / Math.max(1, radius)) * 0.08f
                    - (airborne ? 0.2f : 0.0f);
            var outward = Vec3.atCenterOf(pos).subtract(center);
            if (outward.lengthSqr() <= 1.0E-4) outward = new Vec3(0.0, 0.0, 1.0);
            var modelSeed = state.getSeed(pos);
            samples.add(new BlockSample(
                    pos.immutable(),
                    state,
                    mesh,
                    delay,
                    duration,
                    airborne ? AIRBORNE_HOLD_TICKS : GROUND_HOLD_TICKS,
                    Math.max(0.05f, peak),
                    (float) Mth.atan2(outward.x, outward.z),
                    (((modelSeed >> 1) & 1L) == 0L ? 4.0f : -4.0f) * DEG_TO_RAD,
                    (((modelSeed >> 2) & 1L) == 0L ? 3.4f : -3.4f) * DEG_TO_RAD,
                    0.015f + ((modelSeed >> 3) & 3L) * 0.005f
            ));
        }
        return List.copyOf(samples);
    }

    private static CachedMesh bakeMesh(ClientLevel level, BlockPos pos, BlockState state,
                                       ModelBlockRenderer modelRenderer, BlockStateModelSet modelSet,
                                       boolean cutoutLeaves) {
        var renderState = new MovingBlockRenderState();
        renderState.randomSeedPos = pos;
        renderState.blockPos = pos;
        renderState.blockState = state;
        renderState.biome = level.getBiome(pos);
        renderState.cardinalLighting = level.cardinalLighting();
        renderState.lightEngine = level.getLightEngine();

        var vertices = new EnumMap<ChunkSectionLayer, List<CachedVertex>>(ChunkSectionLayer.class);
        for (var layer : ChunkSectionLayer.values()) vertices.put(layer, new ArrayList<>());
        var forcedLayer = ModelBlockRenderer.forceOpaque(cutoutLeaves, state)
                ? ChunkSectionLayer.SOLID
                : null;
        BlockQuadOutput output = (x, y, z, quad, instance) -> appendQuad(
                vertices.get(forcedLayer == null ? quad.materialInfo().layer() : forcedLayer),
                x, y, z, quad, instance);
        modelRenderer.tesselateBlock(
                output,
                0.0f,
                0.0f,
                0.0f,
                renderState,
                pos,
                state,
                modelSet.get(state),
                state.getSeed(pos)
        );
        return new CachedMesh(
                List.copyOf(vertices.get(ChunkSectionLayer.SOLID)),
                List.copyOf(vertices.get(ChunkSectionLayer.CUTOUT)),
                List.copyOf(vertices.get(ChunkSectionLayer.TRANSLUCENT))
        );
    }

    private static void appendQuad(List<CachedVertex> output, float x, float y, float z,
                                   BakedQuad quad, QuadInstance instance) {
        var faceNormal = quad.direction().getUnitVec3f();
        var lightEmission = quad.materialInfo().lightEmission();
        for (var vertexIndex = 0; vertexIndex < BakedQuad.VERTEX_COUNT; vertexIndex++) {
            var position = quad.position(vertexIndex);
            var packedUv = quad.packedUV(vertexIndex);
            var packedNormal = quad.bakedNormals().normal(vertexIndex);
            var normalX = faceNormal.x();
            var normalY = faceNormal.y();
            var normalZ = faceNormal.z();
            if (!BakedNormals.isUnspecified(packedNormal)) {
                normalX = BakedNormals.unpackX(packedNormal);
                normalY = BakedNormals.unpackY(packedNormal);
                normalZ = BakedNormals.unpackZ(packedNormal);
            }
            output.add(new CachedVertex(
                    position.x() + x,
                    position.y() + y,
                    position.z() + z,
                    ARGB.multiply(instance.getColor(vertexIndex), quad.bakedColors().color(vertexIndex)),
                    UVPair.unpackU(packedUv),
                    UVPair.unpackV(packedUv),
                    instance.overlayCoords(),
                    LightCoordsUtil.lightCoordsWithEmission(
                            instance.getLightCoords(vertexIndex), lightEmission),
                    normalX,
                    normalY,
                    normalZ
            ));
        }
    }

    private static @Nullable BlockPos findSurface(ClientLevel level, BlockPos origin,
                                        int xOffset, int zOffset) {
        for (var yOffset = MAX_Y_OFFSET; yOffset >= MIN_Y_OFFSET; yOffset--) {
            var pos = origin.offset(xOffset, yOffset, zOffset);
            if (!level.hasChunkAt(pos)) continue;
            var state = level.getBlockState(pos);
            if (!renderableGround(level, pos, state)) continue;
            var above = pos.above();
            var aboveState = level.getBlockState(above);
            if (!aboveState.isAir() && !aboveState.getCollisionShape(level, above).isEmpty()) continue;
            return pos.immutable();
        }
        return null;
    }

    private static boolean renderableGround(ClientLevel level, BlockPos pos, BlockState state) {
        return !state.isAir()
                && !state.hasBlockEntity()
                && state.getRenderShape() == RenderShape.MODEL
                && state.getDestroySpeed(level, pos) >= 0.0f
                && state.getFluidState().isEmpty();
    }

    private static boolean insideGroundSector(double xOffset, double zOffset, Vec3 look) {
        var distanceSqr = xOffset * xOffset + zOffset * zOffset;
        if (distanceSqr <= 1.0E-8) return true;
        var inverseDistance = 1.0 / Mth.sqrt((float) (distanceSqr));
        return (xOffset * look.x + zOffset * look.z) * inverseDistance >= GROUND_SECTOR_COS;
    }

    private static Vec3 normalizedLook(float lookX, float lookZ) {
        if (!Float.isFinite(lookX) || !Float.isFinite(lookZ)) return new Vec3(0.0, 0.0, 1.0);
        var look = new Vec3(lookX, 0.0, lookZ);
        return look.lengthSqr() <= 1.0E-8 ? new Vec3(0.0, 0.0, 1.0) : look.normalize();
    }

    private static boolean samplesHaveLayer(List<BlockSample> samples, ChunkSectionLayer layer) {
        for (var sample : samples) {
            if (!sample.mesh.vertices(layer).isEmpty()) return true;
        }
        return false;
    }

    private static long priority(long seed, BlockPos pos) {
        var value = seed ^ pos.asLong() * 0x9E3779B97F4A7C15L;
        value = (value ^ value >>> 30) * 0xBF58476D1CE4E5B9L;
        value = (value ^ value >>> 27) * 0x94D049BB133111EBL;
        return value ^ value >>> 31;
    }

    private static int activeBlockCount() {
        var count = 0;
        for (var timeline : ACTIVE) count += timeline.samples.size();
        return count;
    }

    private static void spawnDebris(ClientLevel level, List<BlockSample> samples, long seed) {
        var random = RandomSource.create(seed ^ 0xD1A57A1B10C5L);
        var stride = Math.max(2, samples.size() / 48);
        for (var index = 0; index < samples.size(); index += stride) {
            var sample = samples.get(index);
            var pos = sample.position;
            level.addParticle(
                    new BlockParticleOption(ParticleTypes.BLOCK, sample.state),
                    pos.getX() + 0.5,
                    pos.getY() + 0.9,
                    pos.getZ() + 0.5,
                    (random.nextDouble() - 0.5) * 0.08,
                    0.03 + random.nextDouble() * 0.05,
                    (random.nextDouble() - 0.5) * 0.08
            );
        }
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ClientLevel level) {
            synchronized (ACTIVE) {
                ACTIVE.removeIf(timeline -> timeline.level == level);
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
    }

    private static void clear() {
        synchronized (ACTIVE) {
            ACTIVE.clear();
            HISTORY.clear();
        }
    }

    private static final class Timeline {
        private final ClientLevel level;
        private final Vec3 center;
        private final List<BlockSample> samples;
        private final double[] sampleAges;
        private final double endTick;
        private final GroundFrame frame;
        private final TemporalEffectHistory.SharedGeometry geometry;
        private long lastNanos;

        private Timeline(
                ClientLevel level,
                Vec3 center,
                long startedNanos,
                List<BlockSample> samples,
                double endTick,
                boolean solid,
                boolean cutout,
                boolean translucent
        ) {
            this.level = level;
            this.center = center;
            this.lastNanos = startedNanos;
            this.samples = samples;
            this.sampleAges = new double[samples.size()];
            this.endTick = endTick;
            frame = new GroundFrame(samples, sampleAges, solid, cutout, translucent);
            long bytes = 128;
            for (var sample : samples) bytes += 384L + 72L * sample.mesh.vertexCount();
            geometry = new TemporalEffectHistory.SharedGeometry(bytes);
        }

        private boolean isFinished() {
            for (int i = 0; i < samples.size(); i++) {
                if (sampleAges[i] <= samples.get(i).timelineEndTick() + 2.0D) {
                    return false;
                }
            }
            return true;
        }

    }

    private record GroundFrame(List<BlockSample> samples, double[] sampleAges,
                               boolean solid, boolean cutout, boolean translucent) {
        private GroundFrame snapshot() {
            return new GroundFrame(samples, sampleAges.clone(), solid, cutout, translucent);
        }

        private boolean hasLayer(ChunkSectionLayer layer) {
            return switch (layer) {
                case SOLID -> solid;
                case CUTOUT -> cutout;
                case TRANSLUCENT -> translucent;
            };
        }
    }

    private record BlockSample(
            BlockPos position,
            BlockState state,
            CachedMesh mesh,
            int delay,
            int duration,
            int holdTicks,
            float peakHeight,
            float yRotRadians,
            float cornerPitchRadians,
            float cornerRollRadians,
            float cornerLift
    ) {
        private float localEndTick() {
            return duration + holdTicks + 2.0f;
        }

        private float timelineEndTick() {
            return delay + localEndTick();
        }
    }

    private record CachedMesh(
            List<CachedVertex> solid,
            List<CachedVertex> cutout,
            List<CachedVertex> translucent
    ) {
        private List<CachedVertex> vertices(ChunkSectionLayer layer) {
            return switch (layer) {
                case SOLID -> solid;
                case CUTOUT -> cutout;
                case TRANSLUCENT -> translucent;
            };
        }

        private int vertexCount() {
            return solid.size() + cutout.size() + translucent.size();
        }

        private boolean isEmpty() {
            return solid.isEmpty() && cutout.isEmpty() && translucent.isEmpty();
        }
    }

    private record CachedVertex(
            float x,
            float y,
            float z,
            int color,
            float u,
            float v,
            int overlay,
            int light,
            float normalX,
            float normalY,
            float normalZ
    ) {
    }
}
