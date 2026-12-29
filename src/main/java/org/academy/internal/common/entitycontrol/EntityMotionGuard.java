package org.academy.internal.common.entitycontrol;

import org.academy.api.common.ability.sovereignty.ControlSovereignty;
import org.academy.internal.common.ability.accelerator.reflection.ActorVectorReflection;
import org.academy.internal.common.authority.CallerAuthority;
import net.minecraft.world.entity.player.Player;
import org.academy.internal.common.sounds.SkillSounds;
import org.academy.internal.server.time.TemporalMutationProtection;
import org.academy.internal.server.time.TemporalBoundaryProtection;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.ability.VectorDefenseProtection;
import org.academy.api.server.ability.teleport.SpatialInterference;
import org.academy.internal.common.ability.accelerator.skills.lv3.VectorDeviation;
import org.academy.internal.common.ability.accelerator.skills.lv4.ReflectionFilter;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.ability.darkmatter.modifier.DarkmatterModifierRuntime;
import org.academy.internal.common.world.effect.StatusEffects;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.jspecify.annotations.Nullable;

import java.lang.StackWalker.StackFrame;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class EntityMotionGuard {
    private static final double POSITION_EPSILON_SQUARED = 1.0e-8;
    private static final int MIN_VISIBLE_EFFECT_DURATION_TICKS = 10;
    private static final StackWalker STACK_WALKER = StackWalker.getInstance(
            Set.of(StackWalker.Option.RETAIN_CLASS_REFERENCE)
    );
    private static final Map<UUID, Imprisonment> IMPRISONMENTS = new ConcurrentHashMap<>();
    private static final ThreadLocal<@Nullable IdentityHashMap<Entity, Integer>> INTERNAL_CORRECTIONS =
            new ThreadLocal<>();
    private static final ThreadLocal<@Nullable ArrayDeque<Entity>> MOTION_SOURCES = new ThreadLocal<>();
    public static boolean externalReset(Entity entity) {
        if (!protectReset(entity)) return false;
        try {
            return STACK_WALKER.walk(frames -> frames
                    .dropWhile(frame -> frame.getDeclaringClass() == EntityMotionGuard.class
                            || frame.getDeclaringClass() == Entity.class && (frame.getMethodName().contains("academy$guardVelocity")
                            || frame.getMethodName().equals("setDeltaMovement"))
                            || frame.getDeclaringClass() == LivingEntity.class && (frame.getMethodName().contains("academy$guardItemUse")
                            || frame.getMethodName().equals("stopUsingItem")))
                    .findFirst().map(frame -> !ControlSovereignty.trusted(CallerAuthority.sourceName(frame))).orElse(false));
        } catch (RuntimeException | LinkageError failure) {
            ControlSovereignty.warn("motion caller", failure);
            return false;
        }
    }

    public static boolean protectReset(Entity entity) {
        try {
            return entity instanceof Player player && ControlSovereignty.velocityGuard(player)
                    && !isInternalCorrection(entity) && (!(entity instanceof ServerPlayer serverPlayer)
                    || !VectorDefenseProtection.usesFilterBackedProtection(serverPlayer)
                    || ReflectionFilter.isForcedMovementProtectionEnabled(serverPlayer));
        } catch (RuntimeException | LinkageError failure) {
            ControlSovereignty.warn("motion policy", failure);
            return false;
        }
    }

    public static void filterVelocity(Entity entity, Vec3 velocity) {
        if (!Vec3.ZERO.equals(velocity) || !protectReset(entity)) entity.setDeltaMovement(velocity);
    }

    public static void filterVelocity(Entity entity, double x, double y, double z) {
        if (x != 0 || y != 0 || z != 0 || !protectReset(entity)) entity.setDeltaMovement(x, y, z);
    }

    public static void filterStop(LivingEntity entity) {
        if (!protectReset(entity)) entity.stopUsingItem();
    }

    public static int filterHurt(LivingEntity entity, int value) {
        return value == 0 && protectReset(entity) ? entity.hurtTime : value;
    }

    private static final ThreadLocal<@Nullable ArrayDeque<CooperativeMotion>> COOPERATIVE_MOTION = new ThreadLocal<>();
    private static final Set<String> GUARDED_ENTRY_METHODS = Set.of(
            "move", "setDeltaMovement", "addDeltaMovement", "lerpMotion",
            "teleport", "teleportTo", "teleportRelative", "teleportSetPosition",
            "absSnapTo", "snapTo", "setPos", "setPosRaw", "copyPosition",
            "randomTeleport"
    );
    private static final Set<String> FORCED_PLAYER_METHODS = Set.of(
            "knockback", "push", "teleport", "teleportTo", "teleportRelative",
            "teleportSetPosition", "absSnapTo", "snapTo", "copyPosition",
            "setPosRaw", "randomTeleport", "lerpMotion", "lerpPositionAndRotationStep"
    );

    public static boolean shouldBlockMovement(Entity entity) {
        return shouldBlockMotion(entity);
    }

    public static boolean shouldBlockMovement(@Nullable Entity entity, @Nullable Vec3 movement) {
        if (entity != null && movement != null) {
            noteAttemptedPosition(entity, entity.position().add(movement));
        }
        return shouldBlockMotion(entity);
    }

    public static boolean shouldBlockVelocity(Entity entity) {
        return shouldBlockMotion(entity);
    }

    public static boolean shouldBlockTeleport(@Nullable Entity entity) {
        return entity != null && !isInternalCorrection(entity) && (DarkmatterModifierRuntime.isTeleportSuppressed(entity)
                || SpatialInterference.blocksTeleport(entity))
                || shouldBlockMotion(entity);
    }

    public static boolean shouldBlockTeleport(Entity entity, Vec3 destination) {
        noteAttemptedPosition(entity, destination);
        return shouldBlockTeleport(entity);
    }

    /** Mirrors teleport admission without settling vector protection or displacement reactions. */
    public static boolean wouldBlockTeleportFrom(Entity source, @Nullable Entity target) {
        if (target == null) return true;
        if (target.level().isClientSide()) return false;
        return DarkmatterModifierRuntime.isTeleportSuppressed(target)
                || SpatialInterference.blocksTeleport(target)
                || source != target && TemporalBoundaryProtection.isProtected(target)
                || target instanceof LivingEntity living && isImprisoned(living)
                || source instanceof ServerPlayer player && target instanceof LivingEntity living
                && lacksCooperativeMotion(source, target)
                && PvpSetting.protectionReason(player, living) != PvpSetting.ProtectionReason.NONE
                || source != target && hasForcedMovementProtection(target);
    }

    public static boolean shouldBlockPositionSnap(Entity entity) {
        return shouldBlockMotion(entity);
    }

    public static boolean shouldBlockSpatialTeleport(Entity entity, Vec3 destination) {
        return !isInternalCorrection(entity) && entity.position().distanceToSqr(destination) > POSITION_EPSILON_SQUARED
                && SpatialInterference.blocksTeleport(entity);
    }

    public static boolean shouldBlockPositionSnap(Entity entity, Vec3 destination) {
        noteAttemptedPosition(entity, destination);
        return shouldBlockMotion(entity);
    }

    public static boolean canApplyMotionFrom(@Nullable Entity source, @Nullable Entity target) {
        if (target == null) return false;
        if (target.level().isClientSide()) return true;
        if (source instanceof ServerPlayer player
                && target instanceof LivingEntity living
                && lacksCooperativeMotion(source, target) && PvpSetting.shouldPrevent(player, living)) return false;
        var imprisoned = target instanceof LivingEntity living && isImprisoned(living);
        if (imprisoned) return false;
        var protectedPlayer = hasForcedMovementProtection(target);
        var shouldProtect = EntityMotionPolicy.shouldBlock(
                false,
                false,
                protectedPlayer,
                source != null,
                source == target,
                false
        );
        if (!shouldProtect) return true;
        settleForcedMovementProtection(target);
        return false;
    }

    public interface MotionScope extends AutoCloseable { @Override void close(); }

    /** Trusted callers establish current cooperation. Imprisonment, temporal and movement defenses still apply. */
    public static MotionScope cooperativeMotion(Entity source, Entity target, boolean cooperative) {
        if (!cooperative) return () -> {};
        var motions = COOPERATIVE_MOTION.get();
        if (motions == null) { motions = new ArrayDeque<>(); COOPERATIVE_MOTION.set(motions); }
        var motion = new CooperativeMotion(source, target.getUUID());
        motions.push(motion);
        var stack = motions;
        return () -> {
            if (stack.peek() != motion) throw new IllegalStateException("Cooperative motion scopes must close in order");
            stack.pop();
            if (stack.isEmpty()) COOPERATIVE_MOTION.remove();
        };
    }

    private static boolean lacksCooperativeMotion(Entity source, Entity target) {
        var motions = COOPERATIVE_MOTION.get();
        return motions == null || motions.stream().noneMatch(motion -> motion.source == source && motion.target.equals(target.getUUID()));
    }

    private record CooperativeMotion(Entity source, UUID target) {}

    public static boolean canManipulateEquipmentFrom(Entity source, @Nullable LivingEntity target) {
        if (target == null) return false;
        if (target.level().isClientSide()) return true;
        if (source instanceof ServerPlayer player
                && PvpSetting.shouldPrevent(player, target)) return false;
        var protectedPlayer = hasForcedMovementProtection(target);
        var shouldProtect = EntityMotionPolicy.shouldBlockExternalManipulation(
                protectedPlayer,
                source == target
        );
        if (!shouldProtect) return true;
        settleForcedMovementProtection(target);
        return false;
    }

    public static boolean canBeImprisoned(@Nullable LivingEntity entity) {
        return entity != null
                && !entity.level().isClientSide()
                && !ignoresImprisonment(entity);
    }

    public static void imprison(LivingEntity entity, String sourceId, long durationTicks) {
        imprison(entity, sourceId, durationTicks, 0.0, null);
    }

    public static void imprison(
            @Nullable LivingEntity entity,
            @Nullable String sourceId,
            long durationTicks,
            double forcedDisplacementThreshold,
            @Nullable Consumer<LivingEntity> forcedDisplacementReaction
    ) {
        if (entity == null || entity.level().isClientSide()
                || sourceId == null || sourceId.isBlank() || durationTicks <= 0L) {
            return;
        }
        if (ignoresImprisonment(entity)) return;
        var now = gameTime(entity);
        IMPRISONMENTS.compute(entity.getUUID(), (ignored, current) -> {
            if (current == null
                    || current.entity.get() != entity
                    || !current.dimensionId.equals(dimensionId(entity))) {
                current = new Imprisonment(entity, entity.position(), dimensionId(entity));
            }
            current.expirations.merge(sourceId, now + durationTicks, Math::max);
            if (sourceId.startsWith("shackle:")) current.shackled = true;
            if (forcedDisplacementReaction != null && forcedDisplacementThreshold > 0.0) {
                current.reactions.put(sourceId, new DisplacementReaction(
                        now + durationTicks,
                        forcedDisplacementThreshold * forcedDisplacementThreshold,
                        forcedDisplacementReaction
                ));
            }
            return current;
        });
        applyImprisonmentEffects(entity, durationTicks);
        runInternalCorrection(entity, () -> entity.setDeltaMovement(Vec3.ZERO));
        entity.hurtMarked = true;
    }

    private static void applyImprisonmentEffects(LivingEntity entity, long durationTicks) {
        var effectDuration = visibleEffectDuration(durationTicks);
        entity.addEffect(visibleImprisonedEffect(effectDuration));
        entity.addEffect(new MobEffectInstance(
                MobEffects.MINING_FATIGUE,
                effectDuration,
                0,
                false,
                true,
                true
        ));
    }

    static MobEffectInstance visibleImprisonedEffect(long durationTicks) {
        return new MobEffectInstance(
                StatusEffects.IMPRISONED,
                visibleEffectDuration(durationTicks),
                0,
                false,
                true,
                true
        );
    }

    static int visibleEffectDuration(long durationTicks) {
        return Math.clamp(durationTicks, MIN_VISIBLE_EFFECT_DURATION_TICKS,
                Integer.MAX_VALUE);
    }

    public static void release(@Nullable LivingEntity entity, @Nullable String sourceId) {
        if (entity == null || entity.level().isClientSide() || sourceId == null) return;
        IMPRISONMENTS.computeIfPresent(entity.getUUID(), (ignored, state) -> {
            state.expirations.remove(sourceId);
            state.updateShackle(entity);
            state.reactions.remove(sourceId);
            return state.expirations.isEmpty() ? null : state;
        });
    }

    public static boolean isImprisoned(@Nullable LivingEntity entity) {
        if (entity == null || entity.level().isClientSide()) return false;
        var state = activeState(entity);
        return state != null && !ignoresImprisonment(entity);
    }

    public static void tick(@Nullable LivingEntity entity) {
        if (entity == null || entity.level().isClientSide()) return;
        var state = activeState(entity);
        if (state == null || ignoresImprisonment(entity)) return;
        if (state.shackled) SkillSounds.SHACKLE_HOLD.loop(entity);
        triggerDisplacementReactions(entity, state, entity.position());
        runInternalCorrection(entity, () -> {
            entity.setDeltaMovement(Vec3.ZERO);
            if (entity.position().distanceToSqr(state.anchor) > POSITION_EPSILON_SQUARED) {
                entity.absSnapTo(state.anchor.x, state.anchor.y, state.anchor.z,
                        entity.getYRot(), entity.getXRot());
            }
        });
        entity.resetFallDistance();
        entity.hurtMarked = true;
    }

    public static boolean correctImprisonedPlayer(@Nullable ServerPlayer player, float yRot, float xRot) {
        if (player == null) return false;
        var state = activeState(player);
        if (state == null || ignoresImprisonment(player)) return false;
        var safeYRot = Float.isFinite(yRot) ? yRot : player.getYRot();
        var safeXRot = Float.isFinite(xRot) ? xRot : player.getXRot();
        runInternalCorrection(player, () -> {
            player.setDeltaMovement(Vec3.ZERO);
            if (player.connection != null) {
                player.connection.teleport(
                        state.anchor.x, state.anchor.y, state.anchor.z,
                        safeYRot, safeXRot
                );
            } else {
                player.absSnapTo(
                        state.anchor.x, state.anchor.y, state.anchor.z,
                        safeYRot, safeXRot
                );
            }
        });
        player.resetFallDistance();
        player.hurtMarked = true;
        return true;
    }

    public static void runInternalCorrection(@Nullable Entity entity, @Nullable Runnable action) {
        if (entity == null || action == null) return;
        var depths = INTERNAL_CORRECTIONS.get();
        if (depths == null) {
            depths = new IdentityHashMap<>();
            INTERNAL_CORRECTIONS.set(depths);
        }
        depths.merge(entity, 1, Integer::sum);
        try {
            action.run();
        } finally {
            int depth = depths.getOrDefault(entity, 0);
            if (depth <= 1) depths.remove(entity);
            else depths.put(entity, depth - 1);
            if (depths.isEmpty()) INTERNAL_CORRECTIONS.remove();
        }
    }

    public static void runWithMotionSource(@Nullable Entity source, @Nullable Runnable action) {
        if (source == null || action == null) {
            if (action != null) action.run();
            return;
        }
        var sources = MOTION_SOURCES.get();
        if (sources == null) {
            sources = new ArrayDeque<>();
            MOTION_SOURCES.set(sources);
        }
        sources.push(source);
        try {
            action.run();
        } finally {
            sources.pop();
            if (sources.isEmpty()) MOTION_SOURCES.remove();
        }
    }

    public static <T extends @Nullable Object> T callWithMotionSource(@Nullable Entity source, @Nullable Supplier<T> action) {
        if (action == null) return null;
        if (source == null) return action.get();
        var sources = MOTION_SOURCES.get();
        if (sources == null) {
            sources = new ArrayDeque<>();
            MOTION_SOURCES.set(sources);
        }
        sources.push(source);
        try {
            return action.get();
        } finally {
            sources.pop();
            if (sources.isEmpty()) MOTION_SOURCES.remove();
        }
    }

    public static boolean testWithMotionSource(@Nullable Entity source, BooleanSupplier action) {
        return Boolean.TRUE.equals(callWithMotionSource(source, action::getAsBoolean));
    }

    private static boolean shouldBlockMotion(@Nullable Entity entity) {
        if (entity == null || entity.level().isClientSide()) return false;
        if (isInternalCorrection(entity)) return false;
        if (TemporalMutationProtection.shouldBlock(entity)) return true;
        var imprisoned = entity instanceof LivingEntity living && isImprisoned(living);
        if (imprisoned) return true;
        var source = currentMotionSourceEntity();
        if (source instanceof ServerPlayer player
                && entity instanceof LivingEntity living
                && lacksCooperativeMotion(source, entity) && PvpSetting.shouldPrevent(player, living)) return true;
        var protectedPlayer = hasForcedMovementProtection(entity);
        if (!protectedPlayer) return false;
        var fallbackSelfSource = source == null && isPlayerSelfSourced(entity);
        var shouldProtect = EntityMotionPolicy.shouldBlock(
                false,
                false,
                true,
                source != null,
                source == entity,
                fallbackSelfSource
        );
        if (!shouldProtect) return false;
        settleForcedMovementProtection(entity);
        return true;
    }

    private static boolean hasForcedMovementProtection(Entity entity) {
        if (entity instanceof LivingEntity living && ActorVectorReflection.active(living)) return true;
        return entity instanceof ServerPlayer player
                && VectorDefenseProtection.usesFilterBackedProtection(player)
                && ReflectionFilter.isForcedMovementProtectionEnabled(player);
    }

    private static boolean tryProtectForcedMovement(ServerPlayer player) {
        if (VectorReflection.Server.isActive(player)) {
            return VectorReflection.Server.tryProtectForcedMovement(player);
        }
        if (VectorDeviation.Server.isActive(player)) {
            return VectorDeviation.Server.tryProtectForcedMovement(player);
        }
        return false;
    }

    private static void settleForcedMovementProtection(Entity entity) {
        if (!(entity instanceof ServerPlayer player)) {
            if (entity instanceof LivingEntity living) ActorVectorReflection.settleMovement(living);
            return;
        }
        // The external action was classified while protection was active, so this attempt must
        // remain blocked even if its CP settlement is rejected. Disable failed protection to
        // prevent later attempts from being stopped for free.
        if (tryProtectForcedMovement(player)) return;
        if (VectorReflection.Server.isActive(player)) {
            VectorReflection.Server.forceDeactivate(player);
        }
        if (VectorDeviation.Server.isActive(player)) {
            VectorDeviation.Server.forceDeactivate(player);
        }
    }

    private static boolean ignoresImprisonment(LivingEntity entity) {
        if (ActorVectorReflection.active(entity)) return true;
        return entity instanceof ServerPlayer player
                && (VectorReflection.Server.isActive(player)
                || VectorDeviation.Server.isActive(player));
    }

    public static @Nullable Entity currentMotionSourceEntity() {
        var sources = MOTION_SOURCES.get();
        return sources == null ? null : sources.peek();
    }

    private static boolean isPlayerSelfSourced(Entity player) {
        return STACK_WALKER.walk(frames -> frames
                .filter(frame -> !isGuardInfrastructure(frame))
                .map(frame -> classifyPlayerFrame(player.getClass(), frame))
                .filter(decision -> decision != FrameDecision.SKIP)
                .findFirst()
                .orElse(FrameDecision.DENY) == FrameDecision.ALLOW);
    }

    private static boolean isGuardInfrastructure(StackFrame frame) {
        return isGuardInfrastructure(frame.getDeclaringClass(), frame.getMethodName());
    }

    static boolean isGuardInfrastructure(@Nullable Class<?> owner, @Nullable String method) {
        if (owner == null || method == null) return false;
        if (owner == EntityMotionGuard.class) return true;
        var name = owner.getName();
        if (name.startsWith("org.academy.mixin.")) return true;
        // Mixin copies injected handlers into the target class, so StackWalker reports
        // Entity/ServerPlayer rather than the original org.academy.mixin owner.
        if (Entity.class.isAssignableFrom(owner) && method.startsWith("academy$guard")) return true;
        return owner == Entity.class && GUARDED_ENTRY_METHODS.contains(method);
    }

    private static FrameDecision classifyPlayerFrame(
            Class<?> concretePlayerClass,
            StackFrame frame
    ) {
        var owner = frame.getDeclaringClass();
        var method = frame.getMethodName();
        if (owner.getName().equals("net.minecraft.server.network.ServerGamePacketListenerImpl")
                && method.equals("handleMovePlayer")) {
            return FrameDecision.ALLOW;
        }
        if (owner.isAssignableFrom(concretePlayerClass)) {
            return FORCED_PLAYER_METHODS.contains(method) ? FrameDecision.DENY : FrameDecision.ALLOW;
        }
        if (owner.getName().startsWith("java.lang.invoke.")
                || owner.getName().startsWith("org.spongepowered.asm.mixin.")) {
            return FrameDecision.SKIP;
        }
        return FrameDecision.DENY;
    }

    private static boolean isInternalCorrection(Entity entity) {
        var depths = INTERNAL_CORRECTIONS.get();
        return depths != null && depths.getOrDefault(entity, 0) > 0;
    }

    private static @Nullable Imprisonment activeState(LivingEntity entity) {
        if (entity.level().isClientSide()) return null;
        var state = IMPRISONMENTS.get(entity.getUUID());
        if (state == null) return null;
        if (entity.isRemoved()
                || state.entity.get() != entity
                || !state.dimensionId.equals(dimensionId(entity))) {
            IMPRISONMENTS.remove(entity.getUUID(), state);
            return null;
        }
        var now = gameTime(entity);
        if (state.expirations.entrySet().removeIf(entry -> entry.getValue() <= now)) {
                state.updateShackle(entity);
            }
        state.reactions.entrySet().removeIf(entry -> entry.getValue().expiration <= now
                || !state.expirations.containsKey(entry.getKey()));
        if (!state.expirations.isEmpty()) return state;
        IMPRISONMENTS.remove(entity.getUUID(), state);
        return null;
    }

    private static long gameTime(Entity entity) {
        return entity.level().getGameTime();
    }

    private static String dimensionId(Entity entity) {
        return entity.level().dimension().identifier().toString();
    }

    private static void noteAttemptedPosition(Entity entity, @Nullable Vec3 destination) {
        if (!(entity instanceof LivingEntity living) || destination == null
                || entity.level().isClientSide() || isInternalCorrection(entity)) {
            return;
        }
        var state = activeState(living);
        if (state != null) triggerDisplacementReactions(living, state, destination);
    }

    private static void triggerDisplacementReactions(
            LivingEntity entity,
            Imprisonment state,
            Vec3 attemptedPosition
    ) {
        var distanceSquared = attemptedPosition.distanceToSqr(state.anchor);
        for (var reaction : state.reactions.values()) {
            if (reaction.triggered || distanceSquared <= reaction.thresholdSquared) continue;
            reaction.triggered = true;
            reaction.callback.accept(entity);
        }
    }

    private enum FrameDecision {
        SKIP,
        ALLOW,
        DENY
    }

    private static final class Imprisonment {
        private final WeakReference<LivingEntity> entity;
        private final Vec3 anchor;
        private final String dimensionId;
        private final Map<String, Long> expirations = new HashMap<>();
        private final Map<String, DisplacementReaction> reactions = new HashMap<>();
        private boolean shackled;

            private void updateShackle(LivingEntity target) {
                if (!shackled || expirations.keySet().stream().anyMatch(id -> id.startsWith("shackle:"))) return;
                shackled = false;
                SkillSounds.SHACKLE_HOLD.stop(target);
                SkillSounds.SHACKLE_RELEASE.play(target);
            }

        private Imprisonment(LivingEntity entity, Vec3 anchor, String dimensionId) {
            this.entity = new WeakReference<>(entity);
            this.anchor = anchor;
            this.dimensionId = dimensionId;
        }
    }

    private static final class DisplacementReaction {
        private final long expiration;
        private final double thresholdSquared;
        private final Consumer<LivingEntity> callback;
        private boolean triggered;

        private DisplacementReaction(
                long expiration,
                double thresholdSquared,
                Consumer<LivingEntity> callback
        ) {
            this.expiration = expiration;
            this.thresholdSquared = thresholdSquared;
            this.callback = callback;
        }
    }

    private EntityMotionGuard() {
    }
}
