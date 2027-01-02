package org.academy.internal.client.render.vfx;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.client.render.graph.type.Value;
import org.academy.api.client.render.vfxgraph.curve.CurveEmission;
import org.academy.api.client.render.vfxgraph.runtime.ActiveEffect;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.academy.api.client.render.vfxgraph.shape.FeatheredWingGeometry;
import org.academy.api.client.render.vfxgraph.shape.HumanoidSurfacePose;
import org.academy.api.common.vfx.EffectScalarTransition;
import org.academy.internal.client.render.effect.FrameContext;
import org.academy.internal.client.time.TemporalEntityPresentation;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.WhiteWingStatePacket;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import java.util.*;

public final class WhiteWingVfxClient {
    private static final String[] GRAPHS = {"white_wings", "white_wing_slash", "white_wing_dash",
            "white_wing_guard", "white_wing_transition"};
    private static final Map<Integer, Visual> VISUALS = new HashMap<>();
    private static @Nullable ClientLevel level;
    private static long originTick;
    private static float time;

    private WhiteWingVfxClient() {
    }

    private static @Nullable Visual current(int entityId) {
        var world = Minecraft.getInstance().level;
        var visual = VISUALS.get(entityId);
        var entity = world == null ? null : world.getEntity(entityId);
        return world == level && entity != null && visual != null && entity.getUUID().equals(visual.state.uuid())
                ? visual : null;
    }

    public static boolean hasState(int entityId) {
        return current(entityId) != null;
    }

    public static int phase(int entityId) {
        var visual = current(entityId);
        if (visual == null) return -1;
        return visual.state.action() < 0 && !visual.state.guardedIds().isEmpty() ? 2 : visual.state.action();
    }

    public static long epoch(int entityId) {
        var v = current(entityId);
        return v == null ? -1 : v.state.epoch();
    }

    public static void receive(WhiteWingStatePacket.State state) {
        var world = Minecraft.getInstance().level;
        if (world == null) return;
        if (level != world) {
            clear();
            level = world;
            originTick = world.getGameTime();
        }
        var entity = world.getEntity(state.entityId());
        if (entity != null && !entity.getUUID().equals(state.uuid())) return;
        var visual = VISUALS.get(state.entityId());
        if (visual != null) {
            var old = visual.state;
            boolean sameEntity = old.uuid().equals(state.uuid());
            if (sameEntity && (state.epoch() < old.epoch()
                    || state.epoch() == old.epoch() && state.sequence() <= old.sequence())) return;
            if (!sameEntity) {
                visual.stop();
                VISUALS.remove(state.entityId());
                visual = null;
            }
        }
        boolean created = visual == null;
        if (created) {
            visual = new Visual(state);
            VISUALS.put(state.entityId(), visual);
        }
        var previous = visual.state;
        if (previous.epoch() != state.epoch()) {
            visual.strokes.clear();
            visual.trail.clear();
        }
        visual.state = state;
        if (state.action() != previous.action() || state.epoch() != previous.epoch())
            visual.actionOrigin = state.start();
        if (state.impact() > 0) {
            visual.impact = Math.clamp(state.impact() / 12, .12f, 1);
            visual.impactAt = time;
            visual.impactPoint = state.start();
        }
        if (state.blade() >= 0 && state.start().distanceToSqr(state.end()) > 1e-6
                && (created || state.tick() != previous.tick() || !state.end().equals(previous.end()))) {
            var stroke = new Stroke(state.start(), state.end(), state.blade(), time);
            if (state.action() == 0) {
                visual.strokes.add(stroke);
                visual.slashAt = time;
            }
            if (state.action() == 1) {
                visual.trail.add(stroke);
                visual.dashAt = time;
            }
        }
    }

    public static void transition(int entityId) {
        var visual = VISUALS.get(entityId);
        if (visual != null) visual.transitionAt = time;
    }

    public static void clear() {
        VISUALS.values().forEach(Visual::stop);
        VISUALS.clear();
        level = null;
        time = 0;
    }

    public static void sample(FrameContext context, Map<Integer, Matrix4f> capturedRoots) {
        var mc = Minecraft.getInstance();
        var world = mc.level;
        if (world == null || level != world) {
            clear();
            return;
        }
        if (!VfxGraphManager.INSTANCE.isInitialized()) return;
        time = Math.max(time, (float) ((world.getGameTime() - originTick + context.partialTick()) / 20.0));
        var camera = context.cameraPos();
        var sorted = new ArrayList<>(VISUALS.entrySet());
        sorted.sort(Comparator.comparingDouble(entry -> {
            var entity = world.getEntity(entry.getKey());
            return entity == null ? Double.MAX_VALUE : entity == mc.player ? -1 : entity.distanceToSqr(camera.x, camera.y, camera.z);
        }));

        int pointsRemaining = 7000;
        for (var entry : sorted) {
            var visual = entry.getValue();
            var entity = world.getEntity(entry.getKey());
            if (!(entity instanceof LivingEntity actor) || !actor.getUUID().equals(visual.state.uuid()) || !actor.isAlive()) {
                visual.stop();
                VISUALS.remove(entry.getKey());
                continue;
            }
            visual.poseTime = (float) (TemporalEntityPresentation.sampleAge(actor, context.partialTick()) / 20.0);
            visual.framePhase = context.partialTick();
            visual.deploy = visual.deployEnvelope.update(visual.state.active() ? 1 : 0, visual.poseTime, .65f);
            visual.guard = visual.guardEnvelope.update(visual.state.action() == 2 || !visual.state.guardedIds().isEmpty() ? 1 : 0, visual.poseTime, .25f);
            visual.speed = (float) Math.min(1, actor.getDeltaMovement().length() / 1.8);
            visual.dash = visual.dashEnvelope.update(visual.state.active() && visual.state.action() == 1 ? 1 : visual.speed,
                    visual.poseTime, .16f);
            visual.strokes.removeIf(stroke -> time - stroke.at > .22f);
            visual.trail.removeIf(stroke -> time - stroke.at > .55f);
            if (!visual.state.active() && visual.state.guardedIds().isEmpty()
                    && visual.deploy <= .001f && visual.guard <= .001f && time - visual.impactAt >= .5f
                    && time - visual.transitionAt >= .8f && visual.strokes.isEmpty() && visual.trail.isEmpty()) {
                visual.stop();
                VISUALS.remove(entry.getKey());
                continue;
            }
            double distance = Math.sqrt(actor.distanceToSqr(camera.x, camera.y, camera.z));
            visual.points = distance > 64 ? 6 : distance > 32 ? 10 : 16;
            visual.primaries = distance > 64 ? 6 : distance > 32 ? 8 : 10;
            visual.secondaries = distance > 64 ? 4 : distance > 32 ? 6 : 8;
            visual.coverts = distance > 64 ? 3 : distance > 32 ? 4 : 6;
            int pointCost = visual.points * (visual.primaries + visual.secondaries + visual.coverts * 2) * 2 + 700;
            boolean visible = distance <= 128 && pointsRemaining >= pointCost;
            if (visible) pointsRemaining -= pointCost;
            float phase = TemporalEntityPresentation.samplePhase(actor, context.partialTick());
            var position = TemporalEntityPresentation.samplePosition(actor, context.partialTick(), phase);
            visual.actorPosition = position;
            var captured = capturedRoots.get(actor.getId());
            var body = HumanoidSurfacePose.get(actor.getId());
            if (captured != null) {
                float pitch = body == null ? (float) Math.atan2(captured.m21(), -captured.m11())
                        : body[HumanoidSurfacePose.BODY].getUnnormalizedRotation(visual.bodyRotation)
                        .getEulerAnglesZYX(visual.bodyEuler).x;
                visual.flightBlend = FeatheredWingGeometry.flightBlend(pitch);
                visual.root.translation(camera).mul(captured).translate(0, .30f, .12f).rotateZ(Mth.PI);
            } else {
                visual.flightBlend = 0;
                float yaw = Mth.rotLerp(phase, actor.yBodyRotO, actor.yBodyRot);
                visual.root.translation((float) position.x, (float) position.y + 1.125f, (float) position.z)
                        .rotateY(Mth.PI - yaw * Mth.DEG_TO_RAD).translate(0, 0, .16f);
            }
            visual.inverse.set(visual.root).invert();
            for (int i = 0; i < GRAPHS.length; i++) {
                boolean needed = switch (i) {
                    case 0 -> visual.deploy > .001f;
                    case 1 -> !visual.strokes.isEmpty();
                    case 2 -> !visual.trail.isEmpty();
                    case 3 -> visual.guard > .001f || time - visual.impactAt < .5f;
                    default -> time - visual.transitionAt < .8f;
                };
                var effect = visual.effects[i];
                if (!needed) {
                    if (effect != null) {
                        effect.stop();
                        visual.effects[i] = null;
                    }
                    continue;
                }
                if (effect == null || effect.isStopped()) effect = visual.effects[i] = create(visual, i);
                effect.bindReplaySubject(actor);
                if (i == 1 || i == 2) effect.setPosition(visual.actionOrigin.toVector3f());
                else effect.setTransform(visual.root);
                effect.setFrameVisible(visible);
                effect.setCullingSphere(position.add(0, 1, 0).toVector3f(),
                        i == 1 ? 35 : i == 2 ? 28 : i == 3 ? 128 : 14);
                var graph = effect.effect();
                graph.setLiveParam("lod_points", Value.of(visual.points));
                graph.setLiveParam("deploy", Value.of(visual.deploy));
                graph.setLiveParam("phase", Value.of((float) (i == 3 ? 2 : visual.state.action())));
                graph.setLiveParam("speed", Value.of(visual.speed));
                graph.setLiveParam("guard_strength", Value.of(visual.guard));
                graph.setLiveParam("impact_strength", Value.of(visual.impact * Math.max(0, 1 - (time - visual.impactAt) / .5f)));
                graph.setLiveParam("opacity", Value.of(i == 1 ? Math.max(0, 1 - (time - visual.slashAt) / .22f)
                        : i == 2 ? Math.max(0, 1 - (time - visual.dashAt) / .55f)
                        : i == 3 ? visual.guard : visual.deploy));
                float transition = Math.clamp((time - visual.transitionAt) / .8f, 0, 1);
                graph.setLiveParam("color", i == 4 ? Value.color(.08f + .92f * transition, .07f + .93f * transition,
                        .1f + .9f * transition, 1 - transition) : Value.color(1, 1, 1, 1));
            }
        }
    }

    private static ActiveEffect create(Visual visual, int index) {
        var effect = VfxGraphManager.INSTANCE.spawn(AcademyCraft.academy("vfxgraph/" + GRAPHS[index]), new Vector3f());
        effect.setRenderDistance(160);
        effect.bindArcs("paths", (out, ignored) -> {
            switch (index) {
                case 0 -> wings(out, visual, false);
                case 1 -> slash(out, visual);
                case 2 -> dash(out, visual);
                case 3 -> shelter(out, visual);
                default -> wings(out, visual, true);
            }
        });
        if (index == 3) {
            effect.bindArcs("halo", (out, ignored) -> circle(out,
                    new Vector3f(0, 1.65f, 0), new Vector3f(0, 1, .6f).normalize(), .56f));
            effect.bindArcs("impact", (out, ignored) -> impact(out, visual));
        }
        return effect;
    }

    private static void wings(CurveEmission out, Visual visual, boolean transition) {
        float transitionProgress = Math.clamp((time - visual.transitionAt) / .8f, 0, 1);
        float strike = Math.max(0, 1 - (time - visual.slashAt) / .25f);
        float flap = ((float) Math.sin(visual.poseTime * 2.2f) * .045f - strike * .16f) * (1 - visual.guard * .8f);
        var pose = new FeatheredWingGeometry.Pose(visual.deploy * (transition ? transitionProgress : 1),
                flap, visual.guard, visual.dash, visual.flightBlend);
        FeatheredWingGeometry.emit(out, pose, visual.primaries, visual.secondaries, visual.coverts,
                visual.points, new Matrix4f(), 1);
    }

    private static void slash(CurveEmission out, Visual visual) {
        var tangent = new Vector3f();
        var normal = new Vector3f();
        for (var stroke : visual.strokes) {
            var path = out.add();
            if (path == null) return;
            var start = WingSlashVisualGeometry.root(stroke.start, stroke.end, stroke.blade).subtract(visual.actionOrigin);
            var end = stroke.end.subtract(visual.actionOrigin);
            tangent.set((float) (end.x - start.x), (float) (end.y - start.y), (float) (end.z - start.z));
            if (tangent.lengthSquared() < 1.0e-6f) tangent.set(0, 0, 1);
            tangent.normalize();
            normal.set(tangent).cross(0, 1, 0);
            if (normal.lengthSquared() < 1.0e-6f) normal.set(tangent).cross(1, 0, 0);
            normal.normalize();
            path.addPoint((float) start.x, (float) start.y, (float) start.z, .75f, 0, normal.x, normal.y, normal.z);
            path.addPoint((float) end.x, (float) end.y, (float) end.z, .75f, 0, normal.x, normal.y, normal.z);
        }
    }

    private static void dash(CurveEmission out, Visual visual) {
        var pose = new FeatheredWingGeometry.Pose(1, -.04f, 0, 1, visual.flightBlend);
        for (int i = Math.max(0, visual.trail.size() - 2), copies = 0; i >= 0 && copies < 2; i -= 2, copies++) {
            var stroke = visual.trail.get(i);
            var translation = visual.root.getTranslation(new Vector3f())
                    .add(stroke.end.subtract(visual.actorPosition).subtract(visual.actionOrigin).toVector3f());
            var transform = new Matrix4f(visual.root).setTranslation(translation);
            FeatheredWingGeometry.emit(out, pose, 4, 3, 2, Math.min(8, visual.points), transform, 1);
        }
    }

    private static void shelter(CurveEmission out, Visual visual) {
        if (level == null) return;
        var pose = new FeatheredWingGeometry.Pose(1, 0, 1, 0);
        for (var entityId : visual.state.guardedIds()) {
            if (out.emitted() >= out.maxPaths()) break;
            if (!(level.getEntity(entityId) instanceof LivingEntity target) || !target.isAlive()) continue;
            var position = TemporalEntityPresentation.samplePosition(target, visual.framePhase);
            var destination = visual.inverse.transformPosition(position.add(0, target.getBbHeight() * .5, 0).toVector3f());
            FeatheredWingGeometry.emit(out, pose, 5, 3, 2, Math.min(12, visual.points),
                    new Matrix4f().translation(destination).scale(.55f), .55f);
        }
    }

    private static void impact(CurveEmission out, Visual visual) {
        float elapsed = time - visual.impactAt;
        if (elapsed < 0 || elapsed >= .5f) return;
        var point = visual.inverse.transformPosition(visual.impactPoint.toVector3f());
        var normal = new Vector3f(point).normalize();
        if (!normal.isFinite()) normal.set(0, 0, 1);
        circle(out, point, normal, .15f + elapsed * 2);
    }

    private static void circle(CurveEmission out, Vector3f center, Vector3f normal, float radius) {
        var path = out.add();
        if (path == null) return;
        var unitNormal = new Vector3f(normal);
        if (unitNormal.lengthSquared() < 1.0e-6f) unitNormal.set(0, 1, 0);
        unitNormal.normalize();
        var rotation = new Quaternionf().rotationTo(new Vector3f(0, 1, 0), unitNormal);
        var point = new Vector3f();
        for (int i = 0; i < out.maxPoints(); i++) {
            float angle = Mth.TWO_PI * i / (out.maxPoints() - 1);
            point.set(Mth.cos(angle) * radius, 0, Mth.sin(angle) * radius).rotate(rotation).add(center);
            path.addPoint(point.x, point.y, point.z, 1, 0, unitNormal.x, unitNormal.y, unitNormal.z);
        }
    }

    private record Stroke(Vec3 start, Vec3 end, int blade, float at) {
    }

    private static final class Visual {
        final @Nullable ActiveEffect[] effects = new ActiveEffect[GRAPHS.length];
        final Matrix4f root = new Matrix4f();
        final Matrix4f inverse = new Matrix4f();
        final Quaternionf bodyRotation = new Quaternionf();
        final Vector3f bodyEuler = new Vector3f();
        final EffectScalarTransition deployEnvelope = new EffectScalarTransition(0);
        final EffectScalarTransition guardEnvelope = new EffectScalarTransition(0);
        final EffectScalarTransition dashEnvelope = new EffectScalarTransition(0);
        final List<Stroke> strokes = new ArrayList<>();
        final List<Stroke> trail = new ArrayList<>();
        WhiteWingStatePacket.State state;
        float deploy, guard, dash, speed, flightBlend, impact, impactAt = -100, slashAt = -100, dashAt = -100;
        float transitionAt = -100;
        float poseTime;
        float framePhase;
        Vec3 impactPoint = Vec3.ZERO;
        Vec3 actionOrigin;
        Vec3 actorPosition = Vec3.ZERO;
        int points = 16, primaries = 10, secondaries = 8, coverts = 6;

        Visual(WhiteWingStatePacket.State state) {
            this.state = state;
            actionOrigin = state.start();
        }

        void stop() {
            for (var effect : effects) if (effect != null) effect.stop();
        }
    }
}
