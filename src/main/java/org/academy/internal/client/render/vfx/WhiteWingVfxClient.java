package org.academy.internal.client.render.vfx;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.academy.api.client.render.graph.type.Value;
import org.academy.api.client.render.vfx.VfxFrameContext;
import org.academy.api.client.render.vfxgraph.runtime.ActiveEffect;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.academy.api.client.render.vfxgraph.shape.FeatheredWingGeometry;
import org.academy.api.client.render.vfxgraph.shape.HumanoidSurfacePose;
import org.academy.api.common.arc.ArcPath;
import org.academy.api.common.arc.PathModifier;
import org.academy.api.common.arc.modifier.TaperModifier;
import org.academy.api.common.arc.modifier.TransformModifier;
import org.academy.api.common.arc.path.CirclePath;
import org.academy.api.common.arc.path.PolylinePath;
import org.academy.api.common.arc.property.AttributeCurve;
import org.academy.api.common.vfx.EffectScalarTransition;
import org.academy.internal.client.time.TemporalEntityPresentation;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.WhiteWingStatePacket;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Articulated paired angel wings. VFXGraph owns feather materials, translucency and bloom. */
public final class WhiteWingVfxClient {
    private static final AttributeCurve UNIFORM_WIDTH = new AttributeCurve(List.of());
    private static final String[] GRAPHS = {"white_wings", "white_wing_slash", "white_wing_dash",
            "white_wing_guard", "white_wing_transition"};
    private static final Map<Integer, Visual> VISUALS = new HashMap<>();
    private static @Nullable ClientLevel level;
    private static long originTick;
    private static float time;
    private WhiteWingVfxClient() {}

    private record Stroke(Vec3 start, Vec3 end, int blade, float at) {}

    private static final class Visual {
        WhiteWingStatePacket.State state;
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
        float deploy, guard, dash, speed, flightBlend, impact, impactAt = -100, slashAt = -100, dashAt = -100;
        float transitionAt = -100;
        float poseTime;
        float framePhase;
        Vec3 impactPoint = Vec3.ZERO;
        Vec3 actionOrigin = Vec3.ZERO;
        Vec3 actorPosition = Vec3.ZERO;
        int points = 16, primaries = 10, secondaries = 8, coverts = 6;
        Visual(WhiteWingStatePacket.State state) { this.state = state; actionOrigin = state.start(); }
        void stop() { for (var effect : effects) if (effect != null) effect.stop(); }
    }

    private static @Nullable Visual current(int entityId) {
        var world = Minecraft.getInstance().level;
        var visual = VISUALS.get(entityId);
        var entity = world == null ? null : world.getEntity(entityId);
        return world == level && entity != null && visual != null && entity.getUUID().equals(visual.state.uuid())
                ? visual : null;
    }
    public static boolean hasState(int entityId) { return current(entityId) != null; }
    public static int phase(int entityId) {
        var visual = current(entityId);
        if (visual == null) return -1;
        return visual.state.action() < 0 && !visual.state.guardedIds().isEmpty() ? 2 : visual.state.action();
    }
    public static long epoch(int entityId) { var v = current(entityId); return v == null ? -1 : v.state.epoch(); }

    public static void receive(WhiteWingStatePacket.State state) {
        var world = Minecraft.getInstance().level;
        if (world == null) return;
        if (level != world) { clear(); level = world; originTick = world.getGameTime(); }
        var entity = world.getEntity(state.entityId());
        if (entity != null && !entity.getUUID().equals(state.uuid())) return;
        var visual = VISUALS.get(state.entityId());
        if (visual != null) {
            var old = visual.state;
            if (old.uuid().equals(state.uuid()) && (state.epoch() < old.epoch()
                    || state.epoch() == old.epoch() && state.sequence() <= old.sequence())) return;
            if (!old.uuid().equals(state.uuid())) { visual.stop(); VISUALS.remove(state.entityId()); visual = null; }
        }
        boolean created = visual == null;
        if (created) { visual = new Visual(state); VISUALS.put(state.entityId(), visual); }
        var previous = visual.state;
        if (previous.epoch() != state.epoch()) { visual.strokes.clear(); visual.trail.clear(); }
        visual.state = state;
        if (state.action() != previous.action()) visual.actionOrigin = state.start();
        if (state.impact() > 0) {
            visual.impact = Math.clamp(state.impact() / 12, .12f, 1);
            visual.impactAt = time; visual.impactPoint = state.start();
        }
        if (state.blade() >= 0 && state.start().distanceToSqr(state.end()) > 1e-6
                && (created || state.tick() != previous.tick() || !state.end().equals(previous.end()))) {
            var stroke = new Stroke(state.start(), state.end(), state.blade(), time);
            if (state.action() == 0) { visual.strokes.add(stroke); visual.slashAt = time; }
            if (state.action() == 1) { visual.trail.add(stroke); visual.dashAt = time; }
        }
    }

    public static void transition(int entityId) {
        var visual = VISUALS.get(entityId);
        if (visual != null) visual.transitionAt = time;
    }

    public static void clear() {
        VISUALS.values().forEach(Visual::stop);
        VISUALS.clear(); level = null; time = 0;
    }

    /** Called before graph rendering, after the avatar renderer has captured its body transform. */
    public static void sample(VfxFrameContext context, Map<Integer, Matrix4f> capturedRoots) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || level != mc.level) { clear(); return; }
        if (!VfxGraphManager.INSTANCE.isInitialized()) return;
        time = Math.max(time, (float) ((context.gameTime() - originTick + context.partialTick()) / 20.0));
        var camera = context.camera().pos();
        var sorted = new ArrayList<>(VISUALS.entrySet());
        sorted.sort(Comparator.comparingDouble(entry -> {
            var entity = level.getEntity(entry.getKey());
            return entity == null ? Double.MAX_VALUE : entity == mc.player ? -1 : entity.distanceToSqr(camera.x, camera.y, camera.z);
        }));
        // Geometry LOD never changes the server's blade collision. Reserve the local actor first.
        int pointsRemaining = 7000;
        for (var entry : sorted) {
            var visual = entry.getValue();
            var entity = level.getEntity(entry.getKey());
            if (!(entity instanceof LivingEntity actor) || !actor.getUUID().equals(visual.state.uuid()) || !actor.isAlive()) {
                visual.stop(); VISUALS.remove(entry.getKey()); continue;
            }
            visual.poseTime = (float) (TemporalEntityPresentation.sampleAge(actor, context.partialTick()) / 20.0);
            visual.framePhase = context.partialTick();
            visual.deploy = visual.deployEnvelope.update(visual.state.active() ? 1 : 0, visual.poseTime, .65f);
            visual.guard = visual.guardEnvelope.update(visual.state.guardedIds().isEmpty() ? 0 : 1, visual.poseTime, .25f);
            visual.speed = (float) Math.min(1, actor.getDeltaMovement().length() / 1.8);
            visual.dash = visual.dashEnvelope.update(visual.state.active() && visual.state.action() == 1 ? 1 : visual.speed,
                    visual.poseTime, .16f);
            visual.strokes.removeIf(stroke -> time - stroke.at > .22f);
            visual.trail.removeIf(stroke -> time - stroke.at > .55f);
            if (!visual.state.active() && visual.state.guardedIds().isEmpty()
                    && visual.deploy <= .001f && visual.guard <= .001f) {
                visual.stop(); VISUALS.remove(entry.getKey()); continue;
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
            visual.flightBlend = captured == null || body == null ? 0 : FeatheredWingGeometry.flightBlend(
                    body[HumanoidSurfacePose.BODY].getUnnormalizedRotation(visual.bodyRotation)
                            .getEulerAnglesZYX(visual.bodyEuler).x);
            if (captured != null) {
                visual.root.translation(camera).mul(captured).translate(0, .30f, .12f).rotateZ(Mth.PI);
            } else {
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
                    if (effect != null) { effect.stop(); visual.effects[i] = null; }
                    continue;
                }
                if (effect == null || effect.isStopped()) effect = visual.effects[i] = create(visual, i);
                effect.bindReplaySubject(actor);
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
        var effect = VfxGraphManager.INSTANCE.spawn(org.academy.AcademyCraft.academy("vfxgraph/" + GRAPHS[index]), new Vector3f());
        effect.setRenderDistance(160);
        effect.bindAnchor((transform, partialTick) -> {
            if (level == null) return false;
            if (index == 1 || index == 2) transform.translation(visual.actionOrigin.toVector3f());
            else transform.set(visual.root);
            return true;
        });
        effect.bindArcs("paths", ignored -> switch (index) {
            case 0 -> wings(visual, false);
            case 1 -> slash(visual);
            case 2 -> dash(visual);
            case 3 -> level == null ? List.of() : shelter(level, visual);
            default -> wings(visual, true);
        });
        if (index == 3) {
            effect.bindArcs("halo", ignored -> List.of(new ArcPath(
                    new CirclePath(new Vector3f(0, 1.65f, 0), new Vector3f(0, 1, .6f).normalize(), .56f), List.of(), 8, List.of())));
            effect.bindArcs("impact", ignored -> impact(visual));
        }
        return effect;
    }

    private static List<ArcPath> wings(Visual visual, boolean transition) {
        float transitionProgress = Math.clamp((time - visual.transitionAt) / .8f, 0, 1);
        float strike = Math.max(0, 1 - (time - visual.slashAt) / .25f);
        float flap = ((float) Math.sin(visual.poseTime * 2.2f) * .045f - strike * .16f) * (1 - visual.guard * .8f);
        var pose = new FeatheredWingGeometry.Pose(visual.deploy * (transition ? transitionProgress : 1),
                flap, visual.guard, visual.dash, visual.flightBlend);
        return FeatheredWingGeometry.paths(pose, visual.primaries, visual.secondaries, visual.coverts, visual.points);
    }

    private static List<ArcPath> slash(Visual visual) {
        var paths = new ArrayList<ArcPath>();
        for (var stroke : visual.strokes) {
            if (paths.size() >= 8) break;
            var start = WingSlashVisualGeometry.root(stroke.start, stroke.end, stroke.blade).subtract(visual.actionOrigin);
            var end = stroke.end.subtract(visual.actionOrigin);
            // Only the feather root is offset: the authoritative terrain-clipped tip stays fixed.
            paths.add(new ArcPath(new PolylinePath(List.of(start.toVector3f(), end.toVector3f())),
                    List.of(new TaperModifier(UNIFORM_WIDTH, .75f)), 1, List.of()));
        }
        return paths;
    }

    private static List<ArcPath> dash(Visual visual) {
        var paths = new ArrayList<ArcPath>();
        var folded = FeatheredWingGeometry.paths(new FeatheredWingGeometry.Pose(1, -.04f, 0, 1, visual.flightBlend),
                4, 3, 2, Math.min(8, visual.points));
        // Two feathered poses mark already travelled positions without a central exhaust trail.
        for (int index = visual.trail.size() - 2, copies = 0; index >= 0 && copies < 2; index -= 2, copies++) {
            var stroke = visual.trail.get(index);
            var translation = visual.root.getTranslation(new Vector3f())
                    .add(stroke.end.subtract(visual.actorPosition).subtract(visual.actionOrigin).toVector3f());
            var transform = new Matrix4f(visual.root).setTranslation(translation);
            paths.addAll(transform(folded, transform, 1));
        }
        return paths;
    }

    private static List<ArcPath> shelter(ClientLevel level, Visual visual) {
        var feathers = FeatheredWingGeometry.paths(new FeatheredWingGeometry.Pose(1, 0, 1, 0),
                5, 3, 2, Math.min(12, visual.points));
        var paths = new ArrayList<ArcPath>();
        for (var entityId : visual.state.guardedIds()) {
            if (!(level.getEntity(entityId) instanceof LivingEntity target) || !target.isAlive()) continue;
            var position = TemporalEntityPresentation.samplePosition(target, visual.framePhase);
            var destination = visual.inverse.transformPosition(position.add(0, target.getBbHeight() * .5, 0).toVector3f());
            paths.addAll(transform(feathers, new Matrix4f().translation(destination).scale(.55f), .55f));
            if (paths.size() >= 256) break;
        }
        return paths;
    }

    private static List<ArcPath> transform(List<ArcPath> source, Matrix4f transform, float widthScale) {
        var result = new ArrayList<ArcPath>(source.size());
        for (var path : source) {
            var modifiers = new ArrayList<PathModifier>(path.modifiers());
            modifiers.add(new TransformModifier(transform));
            modifiers.add(new TaperModifier(UNIFORM_WIDTH, widthScale));
            result.add(new ArcPath(path.path(), modifiers, path.resolution(), path.branches()));
        }
        return result;
    }

    private static List<ArcPath> impact(Visual visual) {
        float elapsed = time - visual.impactAt;
        if (elapsed < 0 || elapsed >= .5f) return List.of();
        var point = visual.inverse.transformPosition(visual.impactPoint.toVector3f());
        var normal = new Vector3f(point).normalize();
        if (!normal.isFinite()) normal.set(0, 0, 1);
        return List.of(new ArcPath(new CirclePath(point, normal, .15f + elapsed * 2), List.of(), 8, List.of()));
    }

}
