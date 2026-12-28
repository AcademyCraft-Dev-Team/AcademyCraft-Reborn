package org.academy.internal.client.render.entitycut;

import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.AddClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.render.LevelRenderEvent;
import org.academy.api.client.render.Render;
import org.academy.api.client.render.cut.CutMesh;
import org.academy.api.client.render.cut.CutTriangle;
import org.academy.api.client.render.cut.CutVertex;
import org.academy.api.client.render.cut.MeshBisector;
import org.academy.api.client.render.entitycut.EntityVisualSnapshot;
import org.academy.api.client.render.entitycut.EntityVisualSnapshotProvider;
import org.academy.api.client.render.entitycut.EntityVisualSnapshots;
import org.academy.api.client.render.entitycut.physics.FragmentBody;
import org.academy.api.client.render.entitycut.physics.CollisionWorld;
import org.academy.api.common.effect.EntityCutEffectRequest;
import org.academy.internal.common.network.EntityCutEffectPacket;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.api.common.network.annotation.SubscribePacket;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Bounded, ephemeral two-piece visuals. Server death and loot never depend on this client service. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class EntityCutClient {
    private static final int MAX_PENDING = 128;
    private static final int MAX_ACTIVE = 16;
    private static final int FREEZE_TICKS = 6;
    private static final int MAX_COLLISION_QUERY_BLOCKS = 4096;
    private static final Map<UUID, Pending> PENDING = new LinkedHashMap<>();
    private static final Map<UUID, Effect> ACTIVE = new LinkedHashMap<>();
    private static final Map<UUID, Long> FINISHED = new HashMap<>();
    private static final Map<UUID, RetainedTarget> RETAINED = new LinkedHashMap<>();
    private static @Nullable ClientLevel scene;
    private static long prepared, committed, renderedFrames;
    private static int lastCapTriangles, lastInputTriangles, lastOutputTriangles, lastOmittedSubmissions;
    private static long collisionContacts;
    private static double maximumSpeed;
    private static boolean initialized;

    private EntityCutClient() {}

    public static void init() {
        if (initialized) return;
        initialized = true;
        MisakaNetworkClient.NETWORK_MANAGER.register(EntityCutClient.class);
    }

    public static void registerProvider(EntityVisualSnapshotProvider provider) {
        EntitySnapshotCapture.register(provider);
    }

    public record Diagnostics(long prepared, long committed, long renderedFrames, int activeEffects,
                              int activePieces, int lastCapTriangles, int lastInputTriangles,
                              int lastOutputTriangles, int lastOmittedSubmissions) {}

    public static Diagnostics diagnostics() {
        return new Diagnostics(prepared, committed, renderedFrames, ACTIVE.size(), (int) ACTIVE.values().stream().filter(Effect::split).count() * 2,
                lastCapTriangles, lastInputTriangles, lastOutputTriangles, lastOmittedSubmissions);
    }

    public record PhysicsDiagnostics(int activeBodies, int sleepingBodies, long collisionContacts, double maximumSpeed) {}

    public static PhysicsDiagnostics physicsDiagnostics() {
        int sleeping = 0;
        for (var effect : ACTIVE.values()) {
            if (effect.positive.body.isSleeping()) sleeping++;
            if (effect.negative.body.isSleeping()) sleeping++;
        }
        return new PhysicsDiagnostics((int) ACTIVE.values().stream().filter(Effect::split).count() * 2, sleeping, collisionContacts, maximumSpeed);
    }

    public static boolean hasSnapshot(UUID targetId) {
        return PENDING.values().stream().anyMatch(p -> p.request.targetId().equals(targetId) && p.snapshot != null);
    }

    @SubscribePacket
    public static void handle(EntityCutEffectPacket packet) {
        updateScene();
        var request = packet.request();
        if (scene == null || !scene.dimension().identifier().equals(request.dimension())
                || request.expiresAtGameTime() < scene.getGameTime() || FINISHED.containsKey(request.sessionId())) return;
        switch (request.phase()) {
            case PREPARE -> {
                if (PENDING.containsKey(request.sessionId()) || ACTIVE.containsKey(request.sessionId()) || PENDING.size() >= MAX_PENDING) return;
                var pending = new Pending(request);
                PENDING.put(request.sessionId(), pending);
                capture(pending);
                prepared++;
            }
            case CANCEL -> {
                PENDING.remove(request.sessionId());
                ACTIVE.remove(request.sessionId());
                FINISHED.put(request.sessionId(), scene.getGameTime() + 80);
            }
            case COMMIT -> {
                if (ACTIVE.containsKey(request.sessionId())) return;
                var pending = PENDING.get(request.sessionId());
                if (pending == null) {
                    if (PENDING.size() >= MAX_PENDING) return;
                    pending = new Pending(request);
                    PENDING.put(request.sessionId(), pending);
                }
                pending.commit = request;
                if (pending.snapshot == null) capture(pending);
                present(pending);
            }
        }
    }

    private static void capture(Pending pending) {
        if (scene == null) return;
        var entity = scene.getEntity(pending.request.entityId());
        if (entity instanceof LivingEntity living && entity.getUUID().equals(pending.request.targetId())) pending.target = living;
        if (pending.target == null) {
            var retained = RETAINED.get(pending.request.targetId());
            if (retained != null && retained.target.getId() == pending.request.entityId()) pending.target = retained.target;
        }
        if (pending.target != null && pending.target.level() == scene) {
            EntityVisualSnapshots.capture(pending.target, 1).ifPresent(snapshot -> pending.snapshot = snapshot);
        }
    }

    /** Retains the exact source object before authoritative cleanup removes its client indexes. */
    public static void retainBeforeRemoval(Entity entity) {
        updateScene();
        if (!(entity instanceof LivingEntity living) || entity.level() != scene) return;
        RETAINED.put(entity.getUUID(), new RetainedTarget(living, scene.getGameTime() + 40));
        while (RETAINED.size() > MAX_PENDING) RETAINED.remove(RETAINED.keySet().iterator().next());
        for (var pending : PENDING.values()) {
            if (pending.request.targetId().equals(entity.getUUID()) && pending.request.entityId() == entity.getId()) {
                pending.target = living;
                if (pending.snapshot == null) capture(pending);
            }
        }
    }

    private static void present(Pending pending) {
        if (pending.commit == null || pending.snapshot == null || scene == null
                || PENDING.get(pending.request.sessionId()) != pending) return;
        long now = scene.getGameTime();
        if (ACTIVE.values().stream().anyMatch(effect -> effect.request.targetId().equals(pending.request.targetId()))) {
            PENDING.remove(pending.request.sessionId());
            FINISHED.put(pending.request.sessionId(), now + 160);
            return;
        }
        if (ACTIVE.size() >= MAX_ACTIVE) {
            var oldest = ACTIVE.entrySet().stream().filter(entry -> entry.getValue().split()
                    && entry.getValue().presentation.ready() && now - entry.getValue().splitStarted >= 6).findFirst().orElse(null);
            if (oldest == null) return;
            ACTIVE.remove(oldest.getKey());
        }
        var request = pending.commit;
        var snapshot = pending.snapshot;
        try {
            var split = MeshBisector.split(snapshot.mesh(), request.plane().point().subtract(snapshot.origin()), request.plane().normal());
            if (!split.intersects() || split.positive().isEmpty() || split.negative().isEmpty()) return;
            ACTIVE.put(request.sessionId(), Effect.prepare(request, snapshot, split.positive(), split.negative(), now));
            PENDING.remove(request.sessionId());
            FINISHED.put(request.sessionId(), now + 160);
            lastCapTriangles = split.capTriangleCount();
            lastInputTriangles = snapshot.mesh().triangles().size();
            lastOutputTriangles = split.positive().triangles().size() + split.negative().triangles().size();
            lastOmittedSubmissions = snapshot.omittedSubmissions();
            committed++;
        } catch (IllegalArgumentException failure) {
            AcademyCraft.LOGGER.debug("Entity cut declined unsupported geometry: {}", failure.getMessage());
        }
    }

    /** Only confirmed dead identities with a successfully built two-piece mesh suppress the vanilla corpse. */
    public static boolean hides(Entity entity) {
        if (entity.isAlive() || entity.level() != scene) return false;
        return hasRenderedReplacement(entity.getUUID());
    }

    public static boolean hasRenderedReplacement(UUID targetId) {
        return ACTIVE.values().stream().anyMatch(effect -> effect.request.targetId().equals(targetId)
                && (effect.frozen.ready() || effect.presentation.ready()));
    }

    public static boolean hasFrozenReplacement(UUID targetId) {
        return ACTIVE.values().stream().anyMatch(effect -> effect.request.targetId().equals(targetId)
                && !effect.split() && effect.frozen.ready());
    }

    public static boolean hasSplitReplacement(UUID targetId) {
        return ACTIVE.values().stream().anyMatch(effect -> effect.request.targetId().equals(targetId)
                && effect.split() && effect.presentation.ready());
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post ignored) {
        updateScene();
        if (scene == null || Minecraft.getInstance().isPaused()) return;
        long now = scene.getGameTime();
        PENDING.values().removeIf(pending -> (pending.commit == null ? pending.request : pending.commit).expiresAtGameTime() <= now);
        for (var pending : List.copyOf(PENDING.values())) {
            if (pending.snapshot == null) capture(pending);
            present(pending);
        }
        ACTIVE.values().removeIf(effect -> effect.presentation.failed() || effect.frozen.failed()
                || effect.request.expiresAtGameTime() <= now || now - effect.started >= 160);
        CollisionWorld world = bounds -> {
            // BlockCollisions also visits empty cells and a one-block border around the bounds.
            double cellsX = Math.floor(bounds.maxX + 1.0e-7) - Math.floor(bounds.minX - 1.0e-7) + 3;
            double cellsY = Math.floor(bounds.maxY + 1.0e-7) - Math.floor(bounds.minY - 1.0e-7) + 3;
            double cellsZ = Math.floor(bounds.maxZ + 1.0e-7) - Math.floor(bounds.minZ - 1.0e-7) + 3;
            double cells = cellsX * cellsY * cellsZ;
            if (!Double.isFinite(cells) || cells > MAX_COLLISION_QUERY_BLOCKS) {
                throw new IllegalArgumentException("Entity cut terrain query budget exceeded");
            }
            var boxes = new ArrayList<AABB>();
            for (var shape : scene.getBlockCollisions(null, bounds)) {
                for (var box : shape.toAabbs()) {
                    if (boxes.size() >= FragmentBody.MAX_COLLISION_BOXES) {
                        throw new IllegalArgumentException("Entity cut collision budget exceeded");
                    }
                    boxes.add(box);
                }
            }
            return boxes;
        };
        ACTIVE.values().removeIf(effect -> {
            try {
                if (!effect.split()) {
                    if (effect.frozen.ready()) {
                        if (effect.freezePresentedAt < 0) effect.freezePresentedAt = now;
                        if (now - effect.freezePresentedAt >= FREEZE_TICKS) effect.splitStarted = now;
                    }
                    return false;
                }
                effect.positive.body.step(0.05, world);
                effect.negative.body.step(0.05, world);
                maximumSpeed = Math.max(maximumSpeed, Math.max(effect.positive.body.snapshot().linearVelocity().length(),
                        effect.negative.body.snapshot().linearVelocity().length()));
                collisionContacts += effect.positive.body.lastContactCount() + effect.negative.body.lastContactCount();
                return false;
            } catch (IllegalArgumentException exhausted) {
                AcademyCraft.LOGGER.debug("Entity cut physics budget exhausted", exhausted);
                effect.positive.body.suspend();
                effect.negative.body.suspend();
                return false;
            }
        });
        FINISHED.values().removeIf(expiry -> expiry <= now);
        RETAINED.values().removeIf(retained -> retained.expires <= now);
    }

    @SubscribeEvent
    public static void render(LevelRenderEvent event) {
        updateScene();
        if (scene == null || ACTIVE.isEmpty()) return;
        for (var effect : ACTIVE.values()) {
            if (effect.presentation.failed()) continue;
            if (!effect.split() || !effect.presentation.ready()) effect.frozen.render(event, false, 0);
            if (!effect.split()) continue;
            float age = (scene.getGameTime() - effect.splitStarted + event.getPartialTick()) / 20;
            submitHalf(event, effect, effect.positive, age, 0);
            submitHalf(event, effect, effect.negative, age, effect.positive.groups.size());
        }
        renderedFrames++;
    }

    private static void submitHalf(LevelRenderEvent event, Effect effect, HalfGeometry half, float age, int groupOffset) {
        var state = half.body.interpolated(event.getPartialTick());
        var origin = state.position().subtract(event.getCameraPosition());
        var center = half.body.centerOfMassLocal();
        var pose = new PoseStack();
        pose.last().set(event.getPoseStack().last());
        pose.translate(origin.x, origin.y, origin.z);
        pose.mulPose(state.orientation());
        pose.translate(-center.x, -center.y, -center.z);
        float alpha = Math.clamp((8 - age) / 0.75f, 0, 1);
        for (int index = 0; index < half.groups.size(); index++) {
            var group = half.groups.get(index);
            int groupIndex = groupOffset + index;
            event.getSubmitNodeCollector().submitCustomGeometry(pose, group.material, (transform, buffer) -> {
                if (effect.presentation.failed()) return;
                try {
                    for (var triangle : group.triangles) {
                        vertex(buffer, transform, triangle.a(), group.cap, alpha);
                        vertex(buffer, transform, triangle.b(), group.cap, alpha);
                        vertex(buffer, transform, triangle.c(), group.cap, alpha);
                        // A,B,C,C gives one real and one degenerate triangle only for QUADS materials.
                        if (group.quads) vertex(buffer, transform, triangle.c(), group.cap, alpha);
                    }
                    effect.presentation.submitted(groupIndex);
                } catch (RuntimeException | LinkageError error) {
                    effect.presentation.fail();
                    AcademyCraft.LOGGER.debug("Entity cut material could not draw; restoring corpse visibility", error);
                }
            });
        }
    }

    private static void vertex(VertexConsumer buffer, PoseStack.Pose pose, CutVertex vertex, boolean cap, float alpha) {
        int color = cap ? 0xFF344A49 : vertex.color();
        int a = (int) (((color >>> 24) & 255) * alpha);
        buffer.addVertex(pose, (float) vertex.position().x, (float) vertex.position().y, (float) vertex.position().z)
                .setColor((color & 0x00FFFFFF) | a << 24).setUv(vertex.u(), vertex.v())
                .setOverlay(vertex.overlay()).setLight(vertex.light())
                .setNormal(pose, (float) vertex.normal().x, (float) vertex.normal().y, (float) vertex.normal().z);
    }

    private static void updateScene() {
        var level = Minecraft.getInstance().level;
        if (level != scene) { clear(); scene = level; }
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut ignored) { clear(); scene = null; }

    @SubscribeEvent
    public static void playerJoined(EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ClientLevel && event.getEntity() instanceof Player player && player.isAlive()) {
            updateScene();
            forgetPlayer(player.getUUID());
        }
    }

    @SubscribeEvent
    public static void playerCloned(ClientPlayerNetworkEvent.Clone event) {
        updateScene();
        forgetPlayer(event.getNewPlayer().getUUID());
    }

    private static void forgetPlayer(UUID targetId) {
        if (scene == null) return;
        RETAINED.remove(targetId);
        PENDING.values().removeIf(pending -> {
            if (!pending.request.targetId().equals(targetId)) return false;
            FINISHED.put(pending.request.sessionId(), scene.getGameTime() + 160);
            return true;
        });
        ACTIVE.values().removeIf(effect -> {
            if (!effect.request.targetId().equals(targetId)) return false;
            FINISHED.put(effect.request.sessionId(), scene.getGameTime() + 160);
            return true;
        });
    }

    @SubscribeEvent
    public static void reload(AddClientReloadListenersEvent event) {
        event.addListener(AcademyCraft.academy("entity_cut_snapshots"),
                (shared, preparation, barrier, apply) -> barrier.wait(null).thenRunAsync(EntityCutClient::clear, apply));
    }

    public static void clear() { PENDING.clear(); ACTIVE.clear(); FINISHED.clear(); RETAINED.clear(); }

    private static final class Pending {
        final EntityCutEffectRequest request;
        @Nullable EntityVisualSnapshot snapshot;
        @Nullable LivingEntity target;
        @Nullable EntityCutEffectRequest commit;
        Pending(EntityCutEffectRequest request) { this.request = request; }
    }

    private record RetainedTarget(LivingEntity target, long expires) {}

    private record MaterialGroup(RenderType material, boolean cap, boolean quads, List<CutTriangle> triangles) {
        private MaterialGroup {
            triangles = List.copyOf(triangles);
        }
    }

    /** Prepared once: bounds calculation and material grouping never occur during frame submission. */
    private record HalfGeometry(FragmentBody body, List<MaterialGroup> groups) {
        private HalfGeometry {
            groups = List.copyOf(groups);
        }

        static HalfGeometry prepare(CutMesh mesh, EntityVisualSnapshot snapshot) {
            if (mesh.isEmpty()) throw new IllegalArgumentException("An entity cut half must contain geometry");
            var grouped = new LinkedHashMap<Integer, List<CutTriangle>>();
            for (var triangle : mesh.triangles()) {
                grouped.computeIfAbsent(triangle.materialId(), _ -> new ArrayList<>()).add(triangle);
            }
            var groups = new ArrayList<MaterialGroup>(grouped.size());
            for (var entry : grouped.entrySet()) {
                boolean cap = entry.getKey() < 0;
                var material = cap ? Render.RenderTypes.POS_COLOR_QUADS : snapshot.materials().get(entry.getKey());
                if (material == null) throw new IllegalArgumentException("Missing entity cut material " + entry.getKey());
                for (var element : material.format().getElements()) {
                    var supported = DefaultVertexFormat.ENTITY.getElement(element.name());
                    if (supported == null || !supported.format().equals(element.format())) {
                        throw new IllegalArgumentException("Unsupported entity cut vertex attribute " + element.name());
                    }
                }
                var topology = material.primitiveTopology();
                if (topology != PrimitiveTopology.QUADS && topology != PrimitiveTopology.TRIANGLES) {
                    throw new IllegalArgumentException("Unsupported entity cut primitive topology " + topology);
                }
                groups.add(new MaterialGroup(material, cap, topology == PrimitiveTopology.QUADS, entry.getValue()));
            }
            return new HalfGeometry(FragmentBody.create(mesh, snapshot.origin(), snapshot.velocity()), groups);
        }
    }

    private static final class Effect {
        final EntityCutEffectRequest request;
        final HalfGeometry positive, negative;
        final long started;
        final CutRenderReadiness presentation;
        final FrozenEntityVisual frozen;
        long splitStarted = -1;
        long freezePresentedAt = -1;

        Effect(EntityCutEffectRequest request, EntityVisualSnapshot snapshot, HalfGeometry positive, HalfGeometry negative, long started) {
            this.request = request;
            this.positive = positive;
            this.negative = negative;
            this.started = started;
            presentation = new CutRenderReadiness(positive.groups.size() + negative.groups.size());
            frozen = new FrozenEntityVisual(snapshot);
        }

        boolean split() { return splitStarted >= 0; }
        static Effect prepare(EntityCutEffectRequest request, EntityVisualSnapshot snapshot,
                              CutMesh positiveMesh, CutMesh negativeMesh, long started) {
            var positive = HalfGeometry.prepare(positiveMesh, snapshot);
            var negative = HalfGeometry.prepare(negativeMesh, snapshot);
            var effect = new Effect(request, snapshot, positive, negative, started);
            double totalMass = positive.body.mass() + negative.body.mass();
            double reducedMass = positive.body.mass() * negative.body.mass() / totalMass;
            var positiveCenter = positive.body.snapshot().position();
            var negativeCenter = negative.body.snapshot().position();
            var center = positiveCenter.lerp(negativeCenter, negative.body.mass() / totalMass);
            // Plane.point describes the plane, not an arbitrary lever arm for the impulse.
            var impulsePoint = center.subtract(request.plane().normal().scale(request.plane().signedDistance(center)));
            var impulse = request.plane().normal().scale(reducedMass * 0.65);
            positive.body.addImpulse(impulse, impulsePoint);
            negative.body.addImpulse(impulse.scale(-1), impulsePoint);
            return effect;
        }
    }
}
