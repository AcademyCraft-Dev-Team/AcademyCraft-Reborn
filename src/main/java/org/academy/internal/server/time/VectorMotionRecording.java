package org.academy.internal.server.time;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.academy.api.server.ability.accelerator.VectorTimeEffects;
import org.academy.api.server.team.TeamRelations;
import org.academy.api.server.time.TemporalScope;
import org.academy.api.server.time.TemporalTimeline;
import org.academy.internal.common.ability.program.ProgramProjection;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.common.world.damagesource.FriendlyFireSetting;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Single-use, motion-only playback. Both directions share one dimension reservation and one hard hold. */
final class VectorMotionRecording extends VectorTimeRuntime.Session implements VectorTimeEffects.Recording {
    private static final int MAX_STEP = 8;
    private static final int CONTROL_RANGE = 32;
    final LivingEntity target;
    boolean teleportAttempted;
    private final boolean redirect;
    private final int limit;
    private final TemporalTimeline timeline;
    private final List<TemporalMotion> frames = new ArrayList<>();
    private VectorTimeClaims.Claim control;
    private VectorMotionPath path;
    private int cursor;
    private boolean forward;
    private int sampled;
    private Vec3 expected;

    VectorMotionRecording(LivingEntity actor, LivingEntity target, boolean redirect) {
        super(actor);
        this.target = target;
        this.redirect = redirect;
        limit = redirect ? 40 : 60;
        if (!admitted() || !canStart(target, 0)) throw new IllegalArgumentException("Target cannot be recorded");
        frames.add(TemporalMotion.capture(target));
        expected = target.position();
        sampled = started;
        timeline = time.record(TemporalScope.entities(Set.of(target.getUUID())), limit);
    }

    private boolean admitted() {
        if (teleportAttempted || !eligible(target, true) || target.noPhysics
                || actor.distanceToSqr(target) > CONTROL_RANGE * CONTROL_RANGE) return false;
        if (actor == target) return !redirect;
        if (target instanceof Player || TeamRelations.areAllied(actor, target) || TeamRelations.areAllied(target, actor)
                || actor instanceof Player player && FriendlyFireSetting.shouldPrevent(player, target)) return false;
        return !redirect || hostile(target);
    }

    private boolean recording() {
        return current() && admitted() && timeline.mode() == TemporalTimeline.Mode.RECORDING
                && now() - started < limit && canStart(target, 0);
    }

    private boolean sample() {
        if (!recording() || expected.distanceToSqr(target.position()) > MAX_STEP * MAX_STEP) return false;
        if (sampled != now()) {
            frames.add(TemporalMotion.capture(target));
            sampled = now();
            expected = target.position();
        }
        return true;
    }

    @Override public List<Vec3> preview(double yawDegrees) {
        checkThread();
        if (!Double.isFinite(yawDegrees) || !recording()) return List.of();
        var cursor = frames.getFirst().position();
        var projection = VectorMotionPath.of(cursor, redirect ? yawDegrees : 0);
        var points = new ArrayList<Vec3>(frames.size());
        points.add(cursor);
        for (int i = 1; i < frames.size(); i++) {
            var destination = projection.project(frames.get(i)).position();
            double fraction = travel(cursor, destination);
            if (fraction < 1) {
                if (fraction > 0) points.add(cursor.lerp(destination, fraction));
                break;
            }
            points.add(destination);
            cursor = destination;
        }
        return List.copyOf(points);
    }

    @Override public boolean rewind(double yawDegrees) {
        checkThread();
        if (control != null || !Double.isFinite(yawDegrees) || !sample() || frames.size() < 2) return false;
        path = VectorMotionPath.of(frames.getFirst().position(), redirect ? yawDegrees : 0);
        cursor = frames.size() - 1;
        try {
            // The generic timeline seeks over intermediate frames at 2x. Hold its MOTION lock
            // and apply both samples individually so a new wall cannot be skipped between them.
            timeline.pause();
            control = claims.acquire(target.getUUID(), true, now());
            sampled = now();
            return true;
        } catch (RuntimeException failure) {
            stop();
            throw failure;
        }
    }

    @Override boolean advance() {
        if (control == null) return sample();
        if (!admitted() || timeline.mode() != TemporalTimeline.Mode.PAUSED
                || target.position().distanceToSqr(expected) > 1.0e-8) return false;
        if (sampled == now()) return true;
        sampled = now();
        if (forward) return move(path.project(frames.get(++cursor))) && cursor < frames.size() - 1;
        for (int i = 0; i < 2 && cursor > 0; i++) {
            if (!move(frames.get(--cursor))) return false;
        }
        if (cursor > 0) return true;
        forward = redirect;
        return forward;
    }

    private boolean move(TemporalMotion frame) {
        if (!admitted()) return false;
        double fraction = travel(target.position(), frame.position());
        if (fraction <= 0) return false;
        var next = fraction == 1 ? frame : new TemporalMotion(frame.entityId(),
                target.position().lerp(frame.position(), fraction), Vec3.ZERO, frame.yaw(), frame.pitch(),
                frame.body(), frame.head(), false, target.fallDistance);
        if (!EntityMotionGuard.callWithMotionSource(actor, () -> next.apply(level, target))) return false;
        expected = target.position();
        if (time instanceof TemporalRuntime runtime) runtime.entityTracking().update(target, 0);
        return fraction == 1;
    }

    private double travel(Vec3 start, Vec3 end) {
        if (!Double.isFinite(end.lengthSqr()) || start.distanceToSqr(end) > MAX_STEP * MAX_STEP + 1.0e-6
                || actor != target && actor.position().distanceToSqr(end) > CONTROL_RANGE * CONTROL_RANGE) return 0;
        var delta = end.subtract(start);
        var body = target.getBoundingBox().move(start.subtract(target.position()));
        var swept = body.expandTowards(delta);
        var dest = BlockPos.containing(end);
        if (!ProgramProjection.loadedArea(level, swept.inflate(1)) || !VectorTimeRuntime.permitted(level, actor, dest)) {
            return 0;
        }
        double fraction = 1;
        for (VoxelShape shape : level.getBlockCollisions(target, swept)) {
            for (var box : shape.toAabbs()) fraction = Math.min(fraction, VectorMotionPath.fraction(body, delta, box));
        }
        for (VoxelShape shape : level.getEntityCollisions(target, swept)) {
            for (var box : shape.toAabbs()) fraction = Math.min(fraction, VectorMotionPath.fraction(body, delta, box));
        }
        return fraction;
    }

    @Override void release() {
        try {
            timeline.close();
        } finally {
            if (control != null) control.release(now());
            frames.clear();
        }
    }
}
