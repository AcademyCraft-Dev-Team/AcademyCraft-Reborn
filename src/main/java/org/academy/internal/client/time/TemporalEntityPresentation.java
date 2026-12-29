package org.academy.internal.client.time;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.time.TemporalAccumulator;
import org.academy.internal.common.network.TemporalEntityState;
import org.academy.internal.common.network.TemporalEntityState.Look;
import org.academy.internal.common.network.TemporalEntityState.Sample;
import org.academy.internal.common.network.TemporalClockState;
import org.academy.internal.common.network.TemporalReplayState;
import org.academy.internal.common.network.TemporalVisualFields;
import org.academy.internal.common.time.TemporalPlayerImmunity;
import org.jspecify.annotations.Nullable;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class TemporalEntityPresentation {
    private static final Map<Entity, TemporalEntityState.Anchor> FROZEN = new IdentityHashMap<>();
    private static final Map<Entity, RateState> SCALED = new IdentityHashMap<>();
    private static final Map<LivingEntity, DeathTail> DEATH_TAILS = new IdentityHashMap<>();
    private static final int DEATH_TICKS = 20;
    private static final int MAX_DEATH_TAIL_CLIENT_TICKS = 2_000;

    private TemporalEntityPresentation() {}

    @SubscribeEvent
    public static void register(RegisterClientPayloadHandlersEvent event) {
        event.register(TemporalReplayState.TYPE, (packet, context) -> {
            if (context.player().level() instanceof ClientLevel level) TemporalReplayClient.receive(level, packet);
        });
        event.register(TemporalEntityState.TYPE, (packet, context) -> {
            if (context.player().level() instanceof ClientLevel level) receive(level, packet);
        });
        event.register(TemporalVisualFields.TYPE, (packet, context) -> {
            if (context.player().level() instanceof ClientLevel level) TemporalSpatialPresentation.receive(level, packet);
        });
        event.register(TemporalClockState.TYPE, (packet, context) -> {
            if (context.player().level() instanceof ClientLevel level) TemporalClientClocks.receive(level, packet);
        });
    }

    static void receive(ClientLevel level, TemporalEntityState packet) {
        if (!level.dimension().identifier().equals(packet.dimension())) return;
        var entity = level.getEntity(packet.entityId());
        if (entity == null || !entity.getUUID().equals(packet.uuid())) return;
        if (TemporalPlayerImmunity.isAutomatic(entity)) {
            FROZEN.remove(entity);
            SCALED.remove(entity);
            return;
        }
        if (packet.anchor() == null) {
            var previous = FROZEN.remove(entity);
            if (previous != null && !(entity instanceof Player)) align(entity, previous);
            if (entity instanceof Player) {
                SCALED.remove(entity);
            } else if (packet.scale() != 1.0D || SCALED.containsKey(entity)) {
                var state = SCALED.computeIfAbsent(entity, ignored -> new RateState());
                state.nextScale = packet.scale();
                state.nextSample = packet.sample();
            }
        } else {
            var state = rate(entity);
            if (state != null) {
                if (state.started) state.ageBase += state.ageSpan;
                state.ageSpan = 0.0D;
                state.renderStart = null;
                state.itemMotion = null;
                state.look = null;
                if (state.death != null) state.death.advance(0.0D);
            }
            TemporalReplayClient.anchor(entity, FROZEN.put(entity, packet.anchor()));
            hold(entity);
            TemporalAnimationHistory.anchored(entity);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void join(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ClientLevel level) || DEATH_TAILS.isEmpty()) return;
        var replacement = event.getEntity();
        var track = TemporalReplayClient.track(replacement);
        if (track == null || !track.world() || !track.playing()) return;
        var old = level.getEntity(replacement.getUUID());
        if (!(old instanceof LivingEntity living) || old.getType() != replacement.getType()) return;
        var tail = DEATH_TAILS.get(living);
        if (tail == null || !tail.removeRequested) return;
        // A deferred death can outlive its server removal. UUID lookup rejects the new actor until it leaves.
        DEATH_TAILS.remove(living);
        level.removeEntity(old.getId(), Entity.RemovalReason.DISCARDED);
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ClientLevel) {
            TemporalAnimationHistory.leave(event.getEntity());
            FROZEN.remove(event.getEntity());
            SCALED.remove(event.getEntity());
            replaceEntity(event.getEntity());
        }
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ClientLevel level) {
            TemporalReplayClient.unload(level);
            TemporalSpatialPresentation.unload(level);
            TemporalClientClocks.unload(level);
            FROZEN.keySet().removeIf(entity -> entity.level() == level);
            SCALED.keySet().removeIf(entity -> entity.level() == level);
            DEATH_TAILS.keySet().removeIf(entity -> entity.level() == level);
        }
    }

    public static boolean dispatchTicks(ClientLevel level, Entity entity) {
        if (hold(entity)) return true;
        var state = rate(entity);
        if (state == null || state.dispatching) return false;
        state.ageBase = state.started ? state.ageBase + state.ageSpan : (double) entity.tickCount + 1;
        state.started = true;
        state.scale = state.nextScale;
        state.ageSpan = state.scale;
        var sample = state.nextSample;
        var dying = sample != null && sample.deathTime() > 0;
        if (dying && state.death == null) state.death = new DeathClock(sample.deathTime());
        else if (state.death != null && sample != null && !dying
                && (!(entity instanceof LivingEntity living) || !DEATH_TAILS.containsKey(living))) state.death = null;
        if (state.death != null) {
            state.death.advance(state.scale);
            if (dying) state.death.catchUp(sample.deathTime());
        }
        var itemPosition = sample == null || entity.isPassenger() ? null : sample.itemPosition();
        if (itemPosition != null) {
            if (state.itemMotion == null) state.itemMotion = new ItemMotion(entity.oldPosition());
            state.itemMotion.advance(itemPosition, state.scale);
        } else if (state.itemMotion != null && !entity.isPassenger()) {
            if (state.itemMotion.release()) state.itemMotion = null;
        } else {
            state.itemMotion = null;
        }
        if (entity instanceof LivingEntity living) {
            state.look = NetworkLook.advance(state.look, living, sample == null ? null : sample.look(), state.scale);
        }
        if (state.scale == 1.0D) {
            state.accumulator.reset();
            double vanillaAge = (double) entity.tickCount + 1;
            if (Math.abs(state.ageBase - vanillaAge) < 1.0E-6D) {
                state.ageBase = vanillaAge;
                if (state.look == null && state.itemMotion == null
                        && state.death == null
                        && !(entity instanceof LivingEntity living && living.isDeadOrDying())) {
                    SCALED.remove(entity);
                }
            } else {
                // Bring the sampled age back to the vanilla clock without rewinding on a rate change.
                state.ageSpan = Math.clamp(vanillaAge + 1 - state.ageBase, 0.5D, 1.5D);
            }
            state.renderStart = null;
            return false;
        }
        int ticks = state.accumulator.advance(state.scale, 8);
        state.phase = state.accumulator.credit();
        state.renderStart = state.scale > 1.0D ? entity.position() : null;
        if (state.renderStart != null && entity instanceof LivingEntity living) {
            state.deathStart = living.deathTime;
            state.walkPositionStart = living.walkAnimation.position();
            state.walkSpeedStart = living.walkAnimation.speed(1.0F);
            state.bodyYawStart = living.yBodyRot;
            state.headYawStart = living.yHeadRot;
            state.pitchStart = living.getXRot();
        }
        state.dispatching = true;
        try {
            for (int i = 0; i < ticks && !entity.isRemoved(); i++) level.tickNonPassenger(entity);
        } finally {
            state.dispatching = false;
        }
        state.renderEnd = state.renderStart == null ? null : entity.position();
        return true;
    }

    public static float samplePhase(Entity entity, float frame) {
        if (hold(entity)) return 1.0F;
        if (entity instanceof LocalPlayer player) return TemporalClientRuntime.sampleLocalPlayerPhase(player, frame);
        if (entity instanceof Player player) return TemporalClientRuntime.sampleRemotePlayerPhase(player, frame);
        var state = rate(entity);
        if (state == null || state.scale >= 1.0D) return frame;
        return (float) Math.clamp(state.phase + frame * state.scale, 0.0D, 1.0D);
    }

    /** Position sampled with the same keyframes as the entity renderer. */
    public static Vec3 samplePosition(Entity entity, float frame) {
        return samplePosition(entity, frame, samplePhase(entity, frame));
    }

    public static Vec3 samplePosition(Entity entity, float frame, float phase) {
        var replay = TemporalReplayClient.position(entity, frame);
        if (replay != null) return replay;
        var vanilla = new Vec3(
                Mth.lerp(phase, entity.xOld, entity.getX()),
                Mth.lerp(phase, entity.yOld, entity.getY()),
                Mth.lerp(phase, entity.zOld, entity.getZ())
        );
        var state = rate(entity);
        if (state != null && !entity.isPassenger()) {
            if (state.itemMotion != null) return state.itemMotion.sample(frame, vanilla);
            if (state.renderStart != null && state.renderEnd != null) {
                return state.renderStart.lerp(state.renderEnd, frame);
            }
        }
        return vanilla;
    }

    public static Vec3 sampleEyePosition(Entity entity, float frame, float phase) {
        return samplePosition(entity, frame, phase).add(0, entity.getEyeHeight(), 0);
    }

    public static double sampleAge(Entity entity, float frame) {
        var state = rate(entity);
        double age = state != null && state.started ? state.ageBase + frame * state.ageSpan
                : (double) entity.tickCount + samplePhase(entity, frame);
        return TemporalReplayClient.active() ? TemporalAnimationHistory.sampleAge(entity, frame, age) : age;
    }

    /** Effective visual time rate for non-player entities (0 when frozen, 1 when unscaled). */
    public static double visualScale(Entity entity) {
        if (hold(entity)) return 0.0D;
        var state = rate(entity);
        return state != null && state.started ? state.scale : 1.0D;
    }

    public static void applyRenderState(Entity entity, EntityRenderState renderState, float frame) {
        var track = TemporalReplayClient.track(entity);
        if (track == null || !track.playing()) applyScaledRenderState(entity, renderState, frame);
        if (track != null) {
            TemporalAnimationHistory.apply(entity, renderState, frame);
            if (track.playing()) TemporalReplayClient.applyMotion(entity, renderState, frame);
        }
    }

    private static void applyScaledRenderState(Entity entity, EntityRenderState renderState, float frame) {
        var state = rate(entity);
        if (state == null || !state.started) return;
        renderState.ageInTicks = (float) (state.ageBase + frame * state.ageSpan);
        if (!entity.isPassenger() && (state.renderStart != null || state.itemMotion != null)) {
            var position = samplePosition(entity, frame);
            renderState.x = position.x;
            renderState.y = position.y;
            renderState.z = position.z;
        }
        if (entity instanceof LivingEntity living && renderState instanceof LivingEntityRenderState livingState) {
            if (state.renderStart != null) {
                livingState.walkAnimationPos = Mth.lerp(frame, state.walkPositionStart, living.walkAnimation.position());
                livingState.walkAnimationSpeed = Mth.lerp(frame, state.walkSpeedStart, living.walkAnimation.speed(1.0F));
                float sign = livingState.isUpsideDown ? -1.0F : 1.0F;
                livingState.bodyRot = Mth.rotLerp(frame, state.bodyYawStart, living.yBodyRot);
                float head = Mth.rotLerp(frame, state.headYawStart, living.yHeadRot);
                livingState.yRot = sign * Mth.wrapDegrees(head - livingState.bodyRot);
                livingState.xRot = sign * Mth.lerp(frame, state.pitchStart, living.getXRot());
                if (living.deathTime > 0) {
                    livingState.deathTime = Mth.lerp(frame, (float) state.deathStart, living.deathTime);
                }
            }
            if (state.look != null && !entity.isPassenger()) state.look.apply(livingState, frame);
            if (state.death != null) {
                livingState.deathTime = state.death.sample(frame);
                livingState.hasRedOverlay = true;
            } else if (livingState.deathTime > 0.0F || (living.isDeadOrDying() && state.deathPresentation > 0.0F)) {
                state.deathPresentation = Math.clamp(Math.max(state.deathPresentation, livingState.deathTime),
                        0.0F, DEATH_TICKS);
                livingState.deathTime = state.deathPresentation;
            } else {
                state.deathPresentation = 0.0F;
            }
        }
    }

    /** Vanilla event 60 precedes the removal packet for a completed death animation. */
    public static boolean deferDeathEffect(LivingEntity entity) {
        var state = rate(entity);
        if (entity instanceof Player || state == null) return false;
        if (state.death == null && entity.deathTime < DEATH_TICKS) {
            state.death = new DeathClock(Math.max(1, entity.deathTime));
        }
        if (state.death == null || state.death.age >= DEATH_TICKS) return false;
        DEATH_TAILS.computeIfAbsent(entity, ignored -> new DeathTail());
        return true;
    }

    public static boolean deferDeathRemoval(Entity entity) {
        if (!(entity instanceof LivingEntity living)) return false;
        var tail = DEATH_TAILS.get(living);
        if (tail == null) return false;
        tail.removeRequested = true;
        return true;
    }

    /** A replacement using the same numeric ID must be able to displace the old entity immediately. */
    public static void replaceEntity(@Nullable Entity entity) {
        if (entity instanceof LivingEntity living) DEATH_TAILS.remove(living);
    }

    @SubscribeEvent
    public static void finishDeaths(ClientTickEvent.Post ignored) {
        if (DEATH_TAILS.isEmpty() || Minecraft.getInstance().isPaused()) return;
        for (var entity : List.copyOf(DEATH_TAILS.keySet())) {
            var tail = DEATH_TAILS.get(entity);
            if (tail == null || entity.isRemoved()) continue;
            var state = rate(entity);
            boolean done = state != null && state.death != null
                    ? state.death.age >= DEATH_TICKS : entity.deathTime >= DEATH_TICKS;
            if (done || ++tail.elapsed >= MAX_DEATH_TAIL_CLIENT_TICKS) {
                DEATH_TAILS.remove(entity);
                SCALED.remove(entity);
                entity.handleEntityEvent((byte) 60);
                if (tail.removeRequested && entity.level() instanceof ClientLevel level
                        && level.getEntity(entity.getId()) == entity) {
                    level.removeEntity(entity.getId(), Entity.RemovalReason.DISCARDED);
                }
            }
        }
    }

    private static @Nullable RateState rate(Entity entity) {
        return SCALED.isEmpty() ? null : SCALED.get(entity);
    }

    /** Reconcile vanilla interpolation without replacing the packet decoder's position base. */
    public static boolean hold(Entity entity) {
        if (FROZEN.isEmpty()) return false;
        var anchor = FROZEN.get(entity);
        if (anchor == null) return false;
        if (TemporalPlayerImmunity.isAutomatic(entity)) {
            FROZEN.remove(entity);
            return false;
        }
        if (entity instanceof Player player && TemporalClientRuntime.isImmune(player)
                && !TemporalClientRuntime.isPlayerSimulationPaused(player)) return false;
        var interpolation = entity.getInterpolation();
        if (!entity.position().equals(anchor.position())
                || entity.xOld != anchor.position().x || entity.yOld != anchor.position().y
                || entity.zOld != anchor.position().z || entity.getYRot() != anchor.yaw()
                || entity.getXRot() != anchor.pitch()
                || entity instanceof LivingEntity living
                    && (living.yBodyRot != anchor.bodyYaw() || living.yBodyRotO != anchor.bodyYaw()
                        || living.yHeadRot != anchor.headYaw() || living.yHeadRotO != anchor.headYaw())
                || interpolation != null && interpolation.hasActiveInterpolation()) {
            align(entity, anchor);
        }
        return true;
    }

    private static void align(Entity entity, TemporalEntityState.Anchor anchor) {
        if (entity.getInterpolation() != null) entity.getInterpolation().cancel();
        if (!entity.position().equals(anchor.position())) entity.setPos(anchor.position());
        entity.setYRot(anchor.yaw());
        entity.setXRot(anchor.pitch());
        entity.setOldPosAndRot(anchor.position(), anchor.yaw(), anchor.pitch());
        if (entity instanceof LivingEntity living) {
            living.yBodyRot = living.yBodyRotO = anchor.bodyYaw();
            living.yHeadRot = living.yHeadRotO = anchor.headYaw();
        }
    }

    private static final class RateState {
        private final TemporalAccumulator accumulator = new TemporalAccumulator();
        private double scale = 1.0D;
        private double nextScale;
        private boolean started;
        private double phase;
        private boolean dispatching;
        private @Nullable Vec3 renderStart;
        private @Nullable Vec3 renderEnd;
        private double ageBase;
        private double ageSpan;
        private int deathStart;
        private float deathPresentation;
        private @Nullable DeathClock death;
        private float walkPositionStart;
        private float walkSpeedStart;
        private float bodyYawStart;
        private float headYawStart;
        private float pitchStart;
        private @Nullable Sample nextSample;
        private @Nullable NetworkLook look;
        private @Nullable ItemMotion itemMotion;
    }

    private static final class DeathClock {
        private double age;
        private double span;

        private DeathClock(int age) {
            this.age = age;
        }

        void advance(double rate) {
            age = Math.min(DEATH_TICKS, age + span);
            span = rate;
        }

        void catchUp(int serverAge) {
            // Consume late snapshots without replacing the start of a visible segment.
            span = Math.clamp(serverAge - age, span, 2 * span);
        }

        float sample(float frame) {
            return (float) Math.min(DEATH_TICKS, age + frame * span);
        }
    }

    private static final class ItemMotion {
        private Vec3 from;
        private @Nullable Vec3 target;
        private float phase = 1.0F;
        private float rate;

        private ItemMotion(Vec3 position) {
            from = target = position;
        }

        void advance(Vec3 position, double scale) {
            phase = Math.min(1.0F, phase + rate);
            if (target == null) {
                target = position;
                phase = 0.0F;
            }
            if (!target.equals(position)) {
                // Continue from the last segment, not the locally predicted vanilla position.
                from = target.distanceToSqr(position) > 4096.0D ? position : from.lerp(target, phase);
                target = position;
                phase = 0.0F;
            }
            rate = (float) Math.min(1.0D, scale);
        }

        boolean release() {
            phase = Math.min(1.0F, phase + rate);
            if (target != null) {
                from = from.lerp(target, phase);
                target = null;
                phase = 0.0F;
                rate = 1.0F / 3.0F;
            }
            return phase == 1.0F;
        }

        Vec3 sample(float frame, Vec3 vanilla) {
            return from.lerp(target == null ? vanilla : target, Math.min(1.0F, phase + frame * rate));
        }
    }

    private static final class NetworkLook {
        private Look from;
        private @Nullable Look target;
        private float progress;
        private float rate;

        private NetworkLook(Look from, Look target) {
            this.from = from;
            this.target = target;
        }

        static @Nullable NetworkLook advance(@Nullable NetworkLook current, LivingEntity entity,
                                             @Nullable Look sample, double scale) {
            if (entity.isPassenger()) return null;
            if (current == null) {
                if (sample == null) return null;
                current = new NetworkLook(Look.capture(entity), sample);
            } else {
                current.progress = Math.min(1.0F, current.progress + current.rate);
                if (current.target != null && !current.target.equals(sample)) {
                    // Retarget from the previous frame's endpoint so packet timing cannot rewind the pose.
                    current.from = blend(current.from, current.target, current.progress);
                    current.target = sample;
                    current.progress = 0.0F;
                } else if (current.target == null) {
                    if (sample != null) {
                        current.from = blend(current.from, Look.capture(entity), current.progress);
                        current.target = sample;
                        current.progress = 0.0F;
                    } else if (current.progress == 1.0F) {
                        return null;
                    }
                }
            }
            current.rate = sample == null ? 1.0F / 3.0F : (float) Math.min(1.0D, scale);
            return current;
        }

        void apply(LivingEntityRenderState state, float frame) {
            float sign = state.isUpsideDown ? -1.0F : 1.0F;
            var to = target;
            float body = to == null ? state.bodyRot : to.bodyYaw();
            float head = to == null ? state.bodyRot + sign * state.yRot : to.headYaw();
            float pitch = to == null ? sign * state.xRot : to.pitch();
            float phase = Math.min(1.0F, progress + frame * rate);
            state.bodyRot = Mth.rotLerp(phase, from.bodyYaw(), body);
            state.yRot = sign * Mth.wrapDegrees(Mth.rotLerp(phase, from.headYaw(), head) - state.bodyRot);
            state.xRot = sign * Mth.lerp(phase, from.pitch(), pitch);
        }

        private static Look blend(Look from, Look to, float phase) {
            return new Look(Mth.rotLerp(phase, from.bodyYaw(), to.bodyYaw()),
                    Mth.rotLerp(phase, from.headYaw(), to.headYaw()),
                    Mth.lerp(phase, from.pitch(), to.pitch()));
        }
    }

    private static final class DeathTail {
        private boolean removeRequested;
        private int elapsed;
    }
}
