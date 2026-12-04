package org.academy.internal.client.time;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.time.TemporalAccumulator;
import org.academy.internal.common.network.TemporalEntityState;
import org.academy.internal.common.network.TemporalEntityState.Look;
import org.academy.internal.common.network.TemporalVisualFields;
import org.academy.internal.common.time.TemporalPlayerImmunity;
import org.jspecify.annotations.Nullable;

import java.util.IdentityHashMap;
import java.util.Map;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class TemporalEntityPresentation {
    private static final Map<Entity, TemporalEntityState.Anchor> FROZEN = new IdentityHashMap<>();
    private static final Map<Entity, RateState> SCALED = new IdentityHashMap<>();

    private TemporalEntityPresentation() {}

    @SubscribeEvent
    public static void register(RegisterClientPayloadHandlersEvent event) {
        event.register(TemporalEntityState.TYPE, (packet, context) -> {
            if (context.player().level() instanceof ClientLevel level) receive(level, packet);
        });
        event.register(TemporalVisualFields.TYPE, (packet, context) -> {
            if (context.player().level() instanceof ClientLevel level) TemporalSpatialPresentation.receive(level, packet);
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
                state.nextLook = packet.look();
            }
        } else {
            SCALED.remove(entity);
            FROZEN.put(entity, packet.anchor());
            hold(entity);
        }
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ClientLevel) {
            FROZEN.remove(event.getEntity());
            SCALED.remove(event.getEntity());
        }
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ClientLevel level) {
            TemporalSpatialPresentation.unload(level);
            FROZEN.keySet().removeIf(entity -> entity.level() == level);
            SCALED.keySet().removeIf(entity -> entity.level() == level);
        }
    }

    public static boolean dispatchTicks(ClientLevel level, Entity entity) {
        if (hold(entity)) return true;
        var state = rate(entity);
        if (state == null || state.dispatching) return false;
        state.scale = state.nextScale;
        if (entity instanceof LivingEntity living) {
            state.look = SlowLook.advance(state.look, living, state.nextLook, state.scale);
        }
        if (state.scale == 1.0D) {
            state.renderStart = null;
            if (state.look == null) SCALED.remove(entity);
            return false;
        }
        int ticks = state.accumulator.advance(state.scale, 8);
        state.phase = state.accumulator.credit();
        state.renderStart = ticks > 1 ? entity.position() : null;
        state.ageStart = entity.tickCount;
        state.dispatching = true;
        try {
            for (int i = 0; i < ticks && !entity.isRemoved(); i++) level.tickNonPassenger(entity);
        } finally {
            state.dispatching = false;
        }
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
        var state = rate(entity);
        if (state != null && state.renderStart != null) {
            return state.renderStart.lerp(entity.position(), frame);
        }
        return new Vec3(
                Mth.lerp(phase, entity.xOld, entity.getX()),
                Mth.lerp(phase, entity.yOld, entity.getY()),
                Mth.lerp(phase, entity.zOld, entity.getZ())
        );
    }

    public static Vec3 sampleEyePosition(Entity entity, float frame, float phase) {
        return samplePosition(entity, frame, phase).add(0, entity.getEyeHeight(), 0);
    }

    public static double sampleAge(Entity entity, float frame) {
        var state = rate(entity);
        if (state != null && state.renderStart != null) {
            return Mth.lerp((double) frame, state.ageStart, entity.tickCount);
        }
        return (double) entity.tickCount + samplePhase(entity, frame);
    }

    public static void sampleAcceleratedMotion(Entity entity, EntityRenderState renderState, float frame) {
        var state = rate(entity);
        if (state == null) return;
        if (state.look != null && !entity.isPassenger() && renderState instanceof LivingEntityRenderState livingState) {
            state.look.apply(livingState, frame);
        }
        if (state.renderStart == null) return;
        var position = entity.position();
        renderState.x = Mth.lerp(frame, state.renderStart.x, position.x);
        renderState.y = Mth.lerp(frame, state.renderStart.y, position.y);
        renderState.z = Mth.lerp(frame, state.renderStart.z, position.z);
        renderState.ageInTicks = Mth.lerp(frame, (float) state.ageStart, entity.tickCount);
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
        private double phase;
        private boolean dispatching;
        private @Nullable Vec3 renderStart;
        private int ageStart;
        private @Nullable Look nextLook;
        private @Nullable SlowLook look;
    }

    private static final class SlowLook {
        private Look from;
        private @Nullable Look target;
        private float progress;
        private float rate;

        private SlowLook(Look from, Look target) {
            this.from = from;
            this.target = target;
        }

        static @Nullable SlowLook advance(@Nullable SlowLook current, LivingEntity entity,
                                          @Nullable Look sample, double scale) {
            if (entity.isPassenger()) return null;
            if (current == null) {
                if (sample == null) return null;
                current = new SlowLook(Look.capture(entity), sample);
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
            current.rate = sample == null ? 1.0F / 3.0F : (float) scale;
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
}
