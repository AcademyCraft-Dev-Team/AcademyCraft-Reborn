package org.academy.internal.server.vfx;

import java.util.UUID;
import java.util.Set;
import java.util.HashSet;
import java.util.Map;
import java.util.IdentityHashMap;
import java.util.HashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.api.server.time.TemporalApi;
import org.academy.api.server.time.TemporalChannel;
import org.academy.api.server.util.ServerPlayerUtil;
import org.academy.api.common.vfx.PlasmaChargeVisuals;
import org.academy.internal.common.ability.accelerator.skills.lv5.PlasmaGeneration;
import org.academy.api.common.vfx.EffectUpdateQueue;
import org.academy.internal.common.network.SkillVfxPacket;
import org.academy.api.common.vfx.SkillVfxState;
import org.academy.api.common.vfx.EffectVisibility;
import org.academy.internal.common.world.entity.skill.HighSpeedElectronBeam;
import org.academy.internal.common.world.entity.skill.Plasma;
import org.academy.internal.server.time.TemporalEntityTracking;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.packet.S2CPacket;

import java.util.*;

@EventBusSubscriber
public final class SkillVfxRuntime {
    private static final Map<Entity, Entry> ACTIVE = new IdentityHashMap<>();
    private static final Map<ServerPlayer, EffectUpdateQueue<SkillVfxPacket>> UPDATES = new IdentityHashMap<>();
    private static long nextId;
    private static long physicalTick;
    private static long sentPackets;
    private static long snapshots;

    private SkillVfxRuntime() {
    }

    public static Statistics statistics() {
        var pending = 0;
        long dropped = 0;
        for (var queue : UPDATES.values()) {
            pending += queue.size();
            dropped += queue.dropped();
        }
        return new Statistics(ACTIVE.size(), snapshots, sentPackets, pending, dropped);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.isCanceled() || !(event.getLevel() instanceof ServerLevel)) return;
        var entity = event.getEntity();
        if (entity instanceof HighSpeedElectronBeam || entity instanceof Plasma) {
            ACTIVE.put(entity, new Entry(entity, ++nextId));
        }
    }

    public static void emitBeamFlash(ServerLevel level, Vec3 origin, Vec3 target) {
        var beam = beamFlash(origin, target);
        if (beam == null) return;
        var visual = new BeamPresentation(level);
        visual.update(beam);
        visual.finish(target);
    }

    static SkillVfxState.@Nullable Beam beamFlash(Vec3 origin, Vec3 target) {
        var delta = target.subtract(origin);
        double length = delta.length();
        if (!Double.isFinite(length) || length < 1.0e-6) return null;
        var pitch = (float) Math.toDegrees(-Math.atan2(delta.y, delta.horizontalDistance()));
        var yaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
        return new SkillVfxState.Beam(origin, pitch, yaw, (float) length, 1, 0, 0, 0,
                HighSpeedElectronBeam.MAX_RAY_LIFE_TICKS, 1, 0, 0, Vec3.ZERO, 1, 0, 0, 0);
    }

    public static void emit(ServerLevel level, SkillVfxState state) {
        double radius = switch (state) {
            case SkillVfxState.Burst b -> b.plasmaImpact() ? Math.max(96, b.radius()) : b.radius();
            case SkillVfxState.Smoke s -> s.size() * 2;
            case SkillVfxState.Slash s -> s.scale() * 4;
            case SkillVfxState.DistortionRing ignored -> 4;
            case SkillVfxState.DimensionCut cut -> cut.origin().distanceTo(cut.position()) + 3;
            default -> throw new IllegalArgumentException("Only one-shot VFX may be emitted");
        };
        var packet = new SkillVfxPacket(level.dimension().identifier(), ++nextId, 1, state);
        var range = 96 + radius;
        sentPackets += MisakaNetworkServer.broadcast(level.players(), observer -> ServerPlayerUtil.isOnline(observer)
                && observer.distanceToSqr(state.position()) <= range * range, packet);
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        physicalTick++;
        var iterator = ACTIVE.entrySet().iterator();
        while (iterator.hasNext()) {
            var pair = iterator.next();
            var entity = pair.getKey();
            var entry = pair.getValue();
            var level = (ServerLevel) entity.level();
            var plasma = entity instanceof Plasma p ? p : null;
            var phase = entity instanceof HighSpeedElectronBeam beam
                    ? (beam.hasFired() ? 1 : 0) | (beam.isContinuous() ? 2 : 0) | (beam.isHeldCharge() ? 4 : 0)
                    : (((Plasma) entity).isLaunched() ? 1 : 0);
            boolean transition = phase != entry.phase;
            var previousPlasma = entry.last instanceof SkillVfxState.Plasma p ? p : null;
            var caster = plasma == null || plasma.isLaunched() ? null : level.getEntity(plasma.getOwnerEntityId());
            float plasmaRate = plasma == null ? 1f : plasmaRate(level, plasma, caster);
            var plasmaTarget = plasma == null ? null : plasmaTarget(plasma);
            boolean temporalTransition = plasma != null && previousPlasma != null && (
                    plasmaRate != previousPlasma.tickRate()
                            || (plasma.isLaunched() && previousPlasma.target().distanceToSqr(plasmaTarget) > 1.0E-12));
            if (entry.last == null || transition || temporalTransition || physicalTick - entry.sampledAt >= 5 || entity.isRemoved()) {
                long elapsed = Math.max(1, physicalTick - entry.sampledAt);
                float rate = entry.last == null ? 1f
                        : Math.clamp((entity.tickCount - entry.entityAge) / (float) elapsed, 0f, 64f);
                SkillVfxState state = plasma == null
                        ? captureBeam((HighSpeedElectronBeam) entity, rate)
                        : capturePlasma(plasma, entry, plasmaTarget, plasmaRate, caster != null, elapsed);
                boolean changed = entry.last == null || transition || temporalTransition || meaningfulChange(entry.last, state);
                boolean heartbeat = physicalTick - entry.sentAt >= 20;
                var packet = new SkillVfxPacket(level.dimension().identifier(), entry.id, ++entry.revision, state);

                for (var observer : level.players()) {
                    if (!ServerPlayerUtil.isOnline(observer)) continue;
                    var wasWatching = entry.observers.get(observer.getUUID()) == observer;
                    double range = wasWatching ? 112 : 96;
                    var visible = distanceSquared(state, observer.position()) <= range * range;
                    if (visible) {
                        entry.observers.put(observer.getUUID(), observer);
                        if (!wasWatching || transition || temporalTransition) send(observer, packet);
                        else if (changed || heartbeat) {
                            UPDATES.computeIfAbsent(observer, ignored -> new EffectUpdateQueue<>(256))
                                    .offer(entry.id, packet, physicalTick);
                        }
                    } else if (wasWatching) {
                        send(observer, new SkillVfxPacket(packet.dimension, entry.id, packet.revision,
                                new SkillVfxState.End(entity.position(), true)));
                        entry.observers.remove(observer.getUUID());
                    }
                }
                entry.observers.values().removeIf(player -> player.hasDisconnected() || player.level() != level);
                entry.entityAge = entity.tickCount;
                entry.sampledAt = physicalTick;
                entry.phase = phase;
                entry.last = state;
                snapshots++;
                if (changed || heartbeat) entry.sentAt = physicalTick;
            }
            if (entity.isRemoved()) {
                var end = new SkillVfxPacket(level.dimension().identifier(), entry.id, ++entry.revision,
                        new SkillVfxState.End(entity.position(), false));
                for (var observer : entry.observers.values()) send(observer, end);
                iterator.remove();
            }
        }
        if (UPDATES.isEmpty()) return;
        var batch = new ArrayList<S2CPacket>();
        var queues = UPDATES.entrySet().iterator();
        while (queues.hasNext()) {
            var queued = queues.next();
            var observer = queued.getKey();
            if (observer.hasDisconnected() || !ServerPlayerUtil.isOnline(observer)) {
                queues.remove();
                continue;
            }
            if (queued.getValue().size() == 0) continue;
            batch.clear();
            var dimension = observer.level().dimension().identifier();
            queued.getValue().drain(physicalTick, 10, 8, packet -> {
                if (dimension.equals(packet.dimension)) batch.add(new S2CPacket(packet));
            });
            MisakaNetworkServer.sendBatch(observer, batch);
            sentPackets += batch.size();
        }
    }

    private static float plasmaRate(ServerLevel level, Plasma plasma, @Nullable Entity caster) {
        var subject = plasma.isLaunched() ? plasma : caster;
        if (subject == null) return 1f;
        if (level.tickRateManager().isEntityFrozen(subject)
                || (plasma.isLaunched() && !level.isPositionEntityTicking(plasma.blockPosition()))) {
            return 0f;
        }
        return (float) TemporalApi.get(subject).effectiveScale(subject, TemporalChannel.ENTITY);
    }

    private static Vec3 plasmaTarget(Plasma plasma) {
        var target = plasma.visualTarget();
        if (!plasma.isLaunched()) return target;
        var origin = plasma.position();
        var delta = target.subtract(origin);
        var clipped = TemporalEntityTracking.clipMotion(plasma, delta);
        return clipped == delta ? target : origin.add(clipped);
    }

    private static SkillVfxState.Plasma capturePlasma(
            Plasma plasma, Entry entry, Vec3 target, float rate, boolean hasCaster, long elapsed
    ) {
        var progress = plasma.getGatherProgress();
        float chargeRate = 0f;
        if (!plasma.isLaunched() && progress < 1f) {
            if (hasCaster) {
                chargeRate = rate / PlasmaGeneration.MAX_CHARGE_TICKS;
            } else if (entry.last instanceof SkillVfxState.Plasma previous) {
                chargeRate = Math.clamp((progress - previous.progress()) / elapsed, 0f, 1f);
            }
        }
        return new SkillVfxState.Plasma(plasma.position(), entry.chargeOrigin, target,
                progress, plasma.visualSpeed(), plasma.visualLaunchDelay(), plasma.isLaunched(), rate, chargeRate,
                plasma.isLaunched() ? plasma.getLaunchScale() : PlasmaChargeVisuals.formation(progress));
    }

    private static SkillVfxState.Beam captureBeam(HighSpeedElectronBeam b, float rate) {
        var attachment = b.getAttachment();
        int ownerEntityId = -1, orbitIndex = 0, orbitCount = 0;
        var flags = (b.hasFired() ? 1 : 0) | (b.isContinuous() ? 2 : 0)
                | (b.isHeldCharge() ? 4 : 0) | (b.isReflectionActive() ? 8 : 0);
        if (attachment != null) {
            flags |= 16;
            ownerEntityId = attachment.ownerEntityId();
            orbitIndex = attachment.index();
            orbitCount = attachment.count();
        }
        return new SkillVfxState.Beam(b.position(), b.getXRot(), b.getYRot(), b.getBeamLength(),
                b.getBeamScale(), b.getVisualSideOffset(), Math.max(0, b.currentChargerTicks),
                b.getAttackDelayTicks(), Math.max(0, b.currentRayLifeTicks), flags,
                b.getReflectionDistance(), b.getReflectionReturnLength(), b.getReflectionReturnDirection(), rate,
                ownerEntityId, orbitIndex, orbitCount, b.getVisualAnchor());
    }

    private static boolean meaningfulChange(SkillVfxState old, SkillVfxState next) {
        if (old instanceof SkillVfxState.Beam a && next instanceof SkillVfxState.Beam b) {
            return a.flags() != b.flags() || !a.anchor().equals(b.anchor())
                    || a.position().distanceToSqr(b.position()) > 0.0025
                    || Math.abs(a.xRot() - b.xRot()) > 0.25f || Math.abs(a.yRot() - b.yRot()) > 0.25f
                    || a.length() != b.length() || a.scale() != b.scale() || a.sideOffset() != b.sideOffset()
                    || a.delayTicks() != b.delayTicks() || a.reflectionDistance() != b.reflectionDistance()
                    || a.returnLength() != b.returnLength() || !a.returnDirection().equals(b.returnDirection())
                    || Math.abs(a.tickRate() - b.tickRate()) > 0.01f;
        }
        if (old instanceof SkillVfxState.Plasma a && next instanceof SkillVfxState.Plasma b) {
            return a.launched() != b.launched() || !a.target().equals(b.target()) || a.speed() != b.speed()
                    || Math.abs(a.tickRate() - b.tickRate()) > 0.01f
                    || Math.abs(a.chargeRate() - b.chargeRate()) > 0.0001f;
        }
        return true;
    }

    public static double distanceSquared(SkillVfxState state, Vec3 observer) {
        if (state instanceof SkillVfxState.Beam beam) {
            var end = beam.position().add(Vec3.directionFromRotation(beam.xRot(), beam.yRot())
                    .scale(beam.reflected() ? beam.reflectionDistance() : beam.length()));
            var result = segmentDistance(observer, beam.position(), end);
            if (beam.reflected()) result = Math.min(result,
                    segmentDistance(observer, end, end.add(beam.returnDirection().scale(beam.returnLength()))));
            return result;
        }
        if (state instanceof SkillVfxState.Plasma plasma) {
            var center = plasma.launched() ? plasma.position() : plasma.chargeOrigin().add(0, 64, 0);
            var distance = Math.max(0, observer.distanceTo(center) - (plasma.launched() ? 128 : 152));
            return distance * distance;
        }
        return observer.distanceToSqr(state.position());
    }

    private static double segmentDistance(Vec3 p, Vec3 a, Vec3 b) {
        return EffectVisibility.distanceToSegmentSquared(p.x, p.y, p.z, a.x, a.y, a.z, b.x, b.y, b.z);
    }

    private static void send(ServerPlayer observer, SkillVfxPacket packet) {
        var queue = UPDATES.get(observer);
        if (queue != null) queue.cancel(packet.id);
        MisakaNetworkServer.send(observer, packet);
        sentPackets++;
    }

    @SubscribeEvent
    public static void clear(ServerStoppedEvent ignored) {
        ACTIVE.clear();
        UPDATES.clear();

        physicalTick = 0;
        snapshots = 0;
        sentPackets = 0;
    }

    public record Statistics(int activeEffects, long snapshots, long sentPackets, int pendingUpdates,
                             long droppedUpdates) {
    }

    public static final class BeamPresentation {
        private final ServerLevel level;
        private final long id = ++nextId;
        private final Set<ServerPlayer> observers = new HashSet<>();
        private long revision;

        public BeamPresentation(ServerLevel level) {
            this.level = level;
        }

        public void update(SkillVfxState.Beam beam) {
            var dimension = level.dimension().identifier();
            var snapshot = new SkillVfxPacket(dimension, id, ++revision, beam);
            var hidden = new SkillVfxPacket(dimension, id, revision, new SkillVfxState.End(beam.position(), true));
            observers.removeIf(observer -> {
                if (observer.hasDisconnected() || observer.level() != level) return true;
                if (distanceSquared(beam, observer.position()) <= 96 * 96) return false;
                send(observer, hidden);
                return true;
            });
            for (var observer : level.players()) {
                if (!ServerPlayerUtil.isOnline(observer)) continue;
                if (distanceSquared(beam, observer.position()) <= 96 * 96) {
                    observers.add(observer);
                    send(observer, snapshot);
                }
            }
        }

        public void finish(Vec3 position) {
            var end = new SkillVfxPacket(level.dimension().identifier(), id, ++revision,
                    new SkillVfxState.End(position, false));
            for (var observer : observers) {
                if (!observer.hasDisconnected() && observer.level() == level) send(observer, end);
            }
            observers.clear();
        }
    }

    private static final class Entry {
        final long id;
        final Vec3 chargeOrigin;
        final Map<UUID, ServerPlayer> observers = new HashMap<>();
        @Nullable SkillVfxState last;
        long revision, sampledAt, sentAt;
        int entityAge, phase = -1;

        Entry(Entity entity, long id) {
            this.id = id;
            sampledAt = physicalTick;
            entityAge = entity.tickCount;
            var owner = entity instanceof Plasma p ? entity.level().getEntity(p.getOwnerEntityId()) : null;
            chargeOrigin = owner == null ? entity.position().add(0, -31, 0) : owner.position();
        }
    }
}
