package org.academy.internal.common.ability.meltdowner.beam;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.internal.common.structure.upgrade.damage.LiveStructureDamage;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.common.vfx.SkillVfxState;
import org.academy.api.server.ability.AbilityCastPresentation;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.program.ProgramProjection;
import org.jspecify.annotations.Nullable;
import org.academy.internal.common.ability.level0.skills.OutputControl;
import org.academy.internal.common.ability.shared.linear.LinearSegment;
import org.academy.internal.common.ability.shared.linear.ResolvedLinearAttack;
import org.academy.internal.common.world.entity.skill.HighSpeedElectronBeam;
import org.academy.internal.server.vfx.SkillVfxRuntime;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;

import static org.academy.api.server.ability.WorldBlockTargets.hasChunkAt;

/** Bounded pending program shots, anchored to the coordinates supplied by the node. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class ProgramBeamRuntime {
    private static final int MAX_PENDING = 4096;
    private static final int MAX_PENDING_PER_CASTER = 256;
    private static final Set<Shot> PENDING = new LinkedHashSet<>();

    private ProgramBeamRuntime() {}

    public static boolean canSchedule(ServerPlayer owner) {
        return PENDING.size() < MAX_PENDING
                && PENDING.stream().filter(shot -> shot.owner == owner).count() < MAX_PENDING_PER_CASTER;
    }

    public static Runnable schedule(ServerLevel level, ServerPlayer owner, LinearSegment path,
                                    MeltdownerBeamActions.Pulse pulse, float scale, int delayTicks) {
        return schedule(level, owner, path, pulse, scale, delayTicks, null);
    }

    public static boolean loaded(ProgramProjection projection, ServerPlayer owner, LinearSegment path) {
        if (!projection.validOrigin(owner)) return false;
        var level = projection.level();
        var start = path.start();
        var end = path.end();
        var length = start.distanceTo(end);
        if (length <= 64.0) {
            return ProgramProjection.loadedArea(level, new AABB(start, end).inflate(1.5));
        }
        return ProgramProjection.loadedSegment(level, new AABB(start, start).inflate(0.5),
                end.subtract(start));
    }

    public static Runnable schedule(ServerLevel level, ServerPlayer owner, LinearSegment path,
            MeltdownerBeamActions.Pulse pulse, float scale, int delayTicks, @Nullable ProgramProjection projection) {
        if (!canSchedule(owner)) throw new IllegalStateException("Too many pending program beams");
        var shot = new Shot(level, owner, path, pulse, scale, delayTicks, projection);
        PENDING.add(shot);
        if (delayTicks > 0) shot.visual.update(shot.snapshot(0, null));
        return () -> {
            if (PENDING.remove(shot)) shot.visual.finish(path.start());
        };
    }

    @SubscribeEvent
    public static void retry(ServerTickEvent.Pre event) {
        if (PENDING.stream().anyMatch(shot -> shot.deferred)) settle(event.getServer(), true);
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        settle(event.getServer(), false);
    }

    private static void settle(MinecraftServer server, boolean retry) {
        var ready = new ArrayList<Shot>();
        var iterator = PENDING.iterator();
        while (iterator.hasNext()) {
            var shot = iterator.next();
            if (shot.level.getServer() != server || shot.deferred != retry) continue;
            if (!shot.available()) {
                iterator.remove();
                shot.visual.finish(shot.path.start());
                continue;
            }
            long now = shot.level.getGameTime();
            if (now >= shot.fireAt) {
                ready.add(shot);
            } else if (now >= shot.nextSample) {
                shot.nextSample = now + 20;
                shot.visual.update(shot.snapshot((int) (now - shot.startTick), null));
            }
        }
        for (var shot : ready) {
            if (shot.pulse.destroysBlocks() && !LiveStructureDamage.hasPathBudget(server, shot.owner.getUUID(),
                    MeltdownerBeamActions.hasMeltingSurface(shot.pulse.skill()))) {
                shot.deferred = true;
                continue;
            }
            if (!PENDING.remove(shot)) continue;
            try {
                if (shot.available() && !shot.fire()) {
                    shot.deferred = true;
                    PENDING.add(shot);
                    continue;
                }
            } catch (RuntimeException failure) {
                AcademyCraft.LOGGER.warn("Program beam failed during settlement", failure);
            }
            shot.visual.finish(shot.path.start());
        }
    }

    @SubscribeEvent
    public static void clear(ServerStoppedEvent event) {
        PENDING.removeIf(shot -> shot.level.getServer() == event.getServer());
    }

    private static final class Shot {
        final ServerLevel level;
        final ServerPlayer owner;
        final @Nullable ProgramProjection projection;
        final LinearSegment path;
        final MeltdownerBeamActions.Pulse pulse;
        final float scale;
        final int delay;
        final long startTick;
        final long fireAt;
        final boolean bypassOutput = OutputControl.isOutputAdjustmentBypassed();
        final SkillVfxRuntime.BeamPresentation visual;
        boolean deferred;
        long nextSample;

        Shot(ServerLevel level, ServerPlayer owner, LinearSegment path, MeltdownerBeamActions.Pulse pulse,
             float scale, int delay, @Nullable ProgramProjection projection) {
            this.projection = projection;
            this.level = level;
            this.owner = owner;
            this.path = path;
            this.pulse = pulse;
            this.scale = scale;
            this.delay = delay;
            startTick = level.getGameTime();
            fireAt = startTick + Math.max(1, delay);
            nextSample = startTick + 20;
            visual = new SkillVfxRuntime.BeamPresentation(level);
        }

        boolean available() {
            return (projection == null ? owner.level() == level : level == projection.level() && loaded(projection, owner, path))
                    && owner.isAlive() && !owner.hasDisconnected()
                    && pulse.skill().isEnabled(owner) && hasChunkAt(level, BlockPos.containing(path.start()));
        }

        boolean fire() {
            var attack = bypassOutput
                    ? OutputControl.callWithoutOutputAdjustment(() -> MeltdownerBeamActions.firePulse(level, owner, path, pulse))
                    : MeltdownerBeamActions.firePulse(level, owner, path, pulse);
            if (attack.isEmpty()) return false;
            visual.update(snapshot(delay, attack.orElseThrow()));
            if (pulse.skill() == Skills.SINGLE_HIGH_SPEED_ELECTRON_BEAM.get()) {
                AbilityCastPresentation.triggerPose(owner, SkillCastPoseId.MELT_PALM_BEAM, 10);
            }
            return true;
        }

        SkillVfxState.Beam snapshot(int charge, @Nullable ResolvedLinearAttack attack) {
            var direction = path.direction();
            float pitch = (float) Math.toDegrees(-Math.atan2(direction.y, direction.horizontalDistance()));
            float yaw = (float) Math.toDegrees(Math.atan2(-direction.x, direction.z));
            var redirected = attack == null ? null : attack.returnSegment().orElse(null);
            return new SkillVfxState.Beam(path.start(), pitch, yaw,
                    (float) (attack == null ? path.length() : attack.original().length()), scale, 0,
                    charge, delay, HighSpeedElectronBeam.MAX_RAY_LIFE_TICKS,
                    attack == null ? 0 : redirected == null ? 1 : 9,
                    redirected == null ? 0 : (float) attack.outbound().length(),
                    redirected == null ? 0 : (float) attack.returnVisualLength(),
                    redirected == null ? Vec3.ZERO : redirected.direction(), 1);
        }
    }
}
