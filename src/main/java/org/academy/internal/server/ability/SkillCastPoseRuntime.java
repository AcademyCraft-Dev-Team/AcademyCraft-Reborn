package org.academy.internal.server.ability;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.internal.common.network.SkillCastPosePacket;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkServer;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.academy.internal.common.network.SkillCastPosePacket.*;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class SkillCastPoseRuntime {
    private static final double RANGE_SQUARED = 96 * 96;
    private static final int REFRESH_TICKS = 10;
    private static final int LOOP_DURATION_TICKS = 30;
    private static final Map<MinecraftServer, Map<LivingEntity, TrackedState>> STATES =
            Collections.synchronizedMap(new IdentityHashMap<>());
    private static final PoseUpdate CLEAR = new PoseUpdate(SkillCastPoseId.NONE, (byte) 0, 0, 0, 0);

    private SkillCastPoseRuntime() {
    }

    public static void trigger(LivingEntity actor, SkillCastPoseId pose, int durationTicks,
                               float rollRadians, boolean mirrorHand) {
        var level = serverLevel(actor);
        if (level == null || actor.isRemoved() || !canTrigger(pose, durationTicks, rollRadians)) return;
        var state = getOrCreateState(level, actor);
        broadcast(level, actor, state.trigger(pose, durationTicks, rollRadians, mirrorHand, tick(level)));
    }

    public static void setLoop(LivingEntity actor, SkillCastPoseId pose, Class<?> source, boolean active) {
        var level = serverLevel(actor);
        if (level == null || pose == SkillCastPoseId.NONE) return;
        var key = new LoopSource(pose, source);
        var tracked = states(level).get(actor);
        long now = tick(level);
        if (active) {
            if (!actor.isAlive() || actor.isRemoved()) return;
            publish(level, actor, getOrCreateState(level, actor).setLoop(key, now));
        } else if (tracked != null && tracked.state.loops.remove(key) != null) {
            publish(level, actor, tracked.state.refresh(now));
        }
    }

    public static void beginCharge(LivingEntity actor, SkillCastPoseId pose, Class<?> source, float initialProgress) {
        var level = serverLevel(actor);
        if (level == null || pose == SkillCastPoseId.NONE || !actor.isAlive() || actor.isRemoved()) return;
        var state = getOrCreateState(level, actor);
        publish(level, actor, state.beginCharge(new LoopSource(pose, source), initialProgress, tick(level)));
    }

    public static void updateCharge(LivingEntity actor, SkillCastPoseId pose, Class<?> source, float progress) {
        var level = serverLevel(actor);
        if (level == null || pose == SkillCastPoseId.NONE || !actor.isAlive() || actor.isRemoved()) return;
        var state = getOrCreateState(level, actor);
        publish(level, actor, state.updateCharge(new LoopSource(pose, source), progress, tick(level)));
    }

    public static void endCharge(LivingEntity actor, SkillCastPoseId pose, Class<?> source) {
        var level = serverLevel(actor);
        if (level == null || pose == SkillCastPoseId.NONE) return;
        var tracked = states(level).get(actor);
        if (tracked != null) {
            publish(level, actor, tracked.state.endCharge(new LoopSource(pose, source), tick(level)));
        }
    }

    public static void releaseFromCharge(LivingEntity actor, SkillCastPoseId chargePose, Class<?> source,
                                         SkillCastPoseId releasePose, int durationTicks, float rollRadians,
                                         boolean mirrorHand) {
        var level = serverLevel(actor);
        if (level == null || actor.isRemoved()) return;
        var state = getOrCreateState(level, actor);
        publish(level, actor, state.releaseCharge(new LoopSource(chargePose, source), releasePose,
                durationTicks, rollRadians, mirrorHand, tick(level)));
    }

    public static void clear(LivingEntity actor) {
        var level = serverLevel(actor);
        if (level == null) return;
        if (states(level).remove(actor) != null) {
            broadcast(level, actor, CLEAR);
        }
    }

    private static @Nullable ServerLevel serverLevel(LivingEntity actor) {
        return actor.level() instanceof ServerLevel level && level.getServer().isSameThread() ? level : null;
    }

    private static Map<LivingEntity, TrackedState> states(ServerLevel level) {
        return STATES.computeIfAbsent(level.getServer(), ignored -> new IdentityHashMap<>());
    }

    private static State getOrCreateState(ServerLevel level, LivingEntity actor) {
        return states(level).computeIfAbsent(actor, ignored -> new TrackedState(level, new State())).state;
    }

    private static long tick(ServerLevel level) {
        return Integer.toUnsignedLong(level.getServer().getTickCount());
    }

    private static void publish(ServerLevel level, LivingEntity actor, @Nullable PoseUpdate update) {
        if (update == null) return;
        broadcast(level, actor, update);
        if (update == CLEAR) states(level).remove(actor);
    }

    private static void broadcast(ServerLevel level, LivingEntity actor, PoseUpdate update) {
        var packet = new SkillCastPosePacket(level.dimension().identifier(), actor.getId(), update.pose, update.flags,
                update.duration, update.roll, update.progress);
        for (var observer : level.getChunkSource().chunkMap.getPlayersWatching(actor)) {
            if (observer != actor && !actor.isInvisibleTo(observer)) send(level, actor, observer, packet);
        }
        if (actor instanceof ServerPlayer player) send(level, actor, player, packet);
    }

    private static void send(ServerLevel level, LivingEntity actor, ServerPlayer observer, SkillCastPosePacket packet) {
        if (observer.level() == level && observer.distanceToSqr(actor) <= RANGE_SQUARED
                && observer.connection != null && observer.connection.isAcceptingMessages()) {
            MisakaNetworkServer.send(observer, packet);
        }
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        var states = STATES.get(event.getServer());
        if (states == null) return;
        long now = Integer.toUnsignedLong(event.getServer().getTickCount());
        var iterator = states.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var actor = entry.getKey();
            var tracked = entry.getValue();
            var state = tracked.state;
            if (actor.level() != tracked.level || actor.isRemoved() || !actor.isAlive()) {
                if (actor.level() == tracked.level) {
                    broadcast(tracked.level, actor, CLEAR);
                }
                iterator.remove();
            } else if (state.oneShotUntil <= now) {
                if (state.loops.isEmpty()) iterator.remove();
                else if (state.nextRefresh <= now) {
                    var update = state.refresh(now);
                    if (update != null) broadcast(tracked.level, actor, update);
                }
            }
        }
    }

    @SubscribeEvent
    public static void onLeave(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof LivingEntity actor && event.getLevel() instanceof ServerLevel level) {
            var states = STATES.get(level.getServer());
            if (states != null) {
                var state = states.get(actor);
                if (state != null && state.level == level) states.remove(actor);
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        clear(event.getEntity());
    }

    @SubscribeEvent
    public static void onStopped(ServerStoppedEvent event) {
        STATES.remove(event.getServer());
    }

    private static boolean canTrigger(SkillCastPoseId pose, int durationTicks, float rollRadians) {
        return pose != SkillCastPoseId.NONE && durationTicks > 0 && Float.isFinite(rollRadians);
    }

    static float clampProgress(float progress) {
        return Float.isNaN(progress) ? 0.0f : Math.clamp(progress, 0.0f, 1.0f);
    }

    static boolean shouldBroadcastCharge(float progress, float lastProgress, long now, long lastTick) {
        return Math.abs(progress - lastProgress) >= 0.08f
                || now - lastTick >= 3L
                || (progress == 1.0f && lastProgress < 1.0f);
    }

    record LoopSource(SkillCastPoseId pose, Class<?> source) {}

    record PoseUpdate(SkillCastPoseId pose, byte flags, int duration, float roll, float progress) {}

    private record TrackedState(ServerLevel level, State state) {}

    private static final class LoopEntry {
        private final boolean charging;
        private float chargeProgress;
        private float lastBroadcastProgress;
        private long lastBroadcastTick;

        private LoopEntry(boolean charging, float chargeProgress) {
            this.charging = charging;
            this.chargeProgress = chargeProgress;
        }
    }

    static final class State {
        private final LinkedHashMap<LoopSource, LoopEntry> loops = new LinkedHashMap<>();
        private long oneShotUntil;
        private long nextRefresh;

        PoseUpdate trigger(SkillCastPoseId pose, int durationTicks, float roll, boolean mirrorHand, long now) {
            int duration = Math.min(durationTicks, MAX_DURATION_TICKS);
            oneShotUntil = now + duration;
            nextRefresh = oneShotUntil;
            byte flags = (byte) (FLAG_ACTIVE | (mirrorHand ? FLAG_MIRROR_HAND : 0));
            return new PoseUpdate(pose, flags, duration, roll, 0);
        }

        @Nullable PoseUpdate setLoop(LoopSource key, long now) {
            if (loops.containsKey(key)) return null;
            loops.put(key, new LoopEntry(false, 0));
            return refresh(now);
        }

        @Nullable PoseUpdate beginCharge(LoopSource key, float progress, long now) {
            loops.putLast(key, new LoopEntry(true, clampProgress(progress)));
            return refresh(now);
        }

        @Nullable PoseUpdate updateCharge(LoopSource key, float progress, long now) {
            var entry = loops.get(key);
            if (entry == null || !entry.charging) return beginCharge(key, progress, now);
            entry.chargeProgress = clampProgress(progress);
            if (loops.lastEntry().getValue() != entry
                    || !shouldBroadcastCharge(entry.chargeProgress, entry.lastBroadcastProgress,
                    now, entry.lastBroadcastTick)) return null;
            return refresh(now);
        }

        @Nullable PoseUpdate endCharge(LoopSource key, long now) {
            return removeCharge(key) ? refresh(now) : null;
        }

        @Nullable PoseUpdate releaseCharge(LoopSource key, SkillCastPoseId pose, int durationTicks,
                                           float roll, boolean mirrorHand, long now) {
            removeCharge(key);
            if (canTrigger(pose, durationTicks, roll)) return trigger(pose, durationTicks, roll, mirrorHand, now);
            return refresh(now);
        }

        private boolean removeCharge(LoopSource key) {
            var entry = loops.get(key);
            if (entry == null || !entry.charging) return false;
            loops.remove(key);
            return true;
        }

        @Nullable PoseUpdate refresh(long now) {
            if (oneShotUntil > now) return null;
            var top = loops.lastEntry();
            if (top == null) return CLEAR;
            var entry = top.getValue();
            byte flags = FLAG_ACTIVE | FLAG_LOOPING;
            if (entry.charging) {
                flags |= FLAG_CHARGING;
                entry.lastBroadcastProgress = entry.chargeProgress;
                entry.lastBroadcastTick = now;
            }
            nextRefresh = now + REFRESH_TICKS;
            return new PoseUpdate(top.getKey().pose(), flags, LOOP_DURATION_TICKS, 0, entry.chargeProgress);
        }
    }
}
