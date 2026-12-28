package org.academy.internal.common.ability.aeromanip.movement;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.common.effect.CutPlane;
import org.academy.api.server.ability.SkillSound;
import org.academy.api.server.effect.EntityCutEffects;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.aeromanip.AeromanipSuffocationRuntime;
import org.academy.internal.common.ability.aeromanip.targeting.AeromanipTargeting;
import org.academy.internal.common.ability.aeromanip.vfx.AeromanipVfx;
import org.academy.internal.common.sounds.SkillSounds;
import org.academy.internal.common.world.damagesource.SkillDamageUtil;
import org.academy.internal.server.ability.AbilitySystemServer;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

@EventBusSubscriber
public final class AeromanipDisplacementTracker {
    static final int MARK_DURATION_TICKS = 100;
    static final int SETTLEMENT_INTERVAL_TICKS = 10;
    static final double DISTANCE_PER_DAMAGE_STEP = 0.2;
    static final float DAMAGE_PER_DISTANCE_STEP = 2.0f;
    private static final double DAMAGE_PER_BLOCKED_BLOCK = 2.0;
    static final float INITIAL_DAMAGE = 2.0f;
    static final float MAX_SETTLEMENT_DAMAGE = 20.0f;
    static final int INITIAL_HIT_INTERVAL_TICKS = 20;
    private static final Map<LivingEntity, Long> INITIAL_HITS = new WeakHashMap<>();
    private static final double MOTION_EPSILON_SQUARED = 1.0e-8;
    private static final Map<UUID, Ticket> TICKETS = new HashMap<>();
    private static final EquipmentSlot[] ARMOR_SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };

    private AeromanipDisplacementTracker() {
    }

    public static void mark(ServerPlayer owner, @Nullable Entity target) {
        if (target == null) return;
        var velocity = target.getDeltaMovement();
        mark(owner, target, velocity, velocity);
    }

    public static void mark(
            ServerPlayer owner,
            Entity target,
            Vec3 previousVelocity,
            Vec3 appliedVelocity
    ) {
        mark(owner, target, previousVelocity, appliedVelocity, null);
    }

    public static void mark(
            @Nullable ServerPlayer owner,
            @Nullable Entity target,
            Vec3 previousVelocity,
            Vec3 appliedVelocity,
            @Nullable CutPlane cutPlane
    ) {
        if (owner == null || target == null || target == owner || target.isRemoved()
                || !(target instanceof LivingEntity living) || owner.level() != target.level()
                || !finite(previousVelocity) || !finite(appliedVelocity)
                || !Skills.TURBULENT_CAVITATION.get().isEnabled(owner)
                || !AeromanipTargeting.canAffectNegatively(owner, target)) return;
        var now = target.level().getGameTime();
        var cut = cutPlane == null ? null : new DisplacementCut(cutPlane, target.position());
        var current = TICKETS.get(target.getUUID());
        if (current != null && current.ownerId.equals(owner.getUUID())
                && current.dimension.equals(target.level().dimension())) {
            current.expiresAt = now + MARK_DURATION_TICKS;
            current.recordAppliedMotion(previousVelocity, appliedVelocity);
            current.cut = cut;
            return;
        }
        var ticket = new Ticket(
                owner.getUUID(), target.level().dimension(), target.position(),
                now + MARK_DURATION_TICKS, now + SETTLEMENT_INTERVAL_TICKS);
        ticket.recordAppliedMotion(previousVelocity, appliedVelocity);
        ticket.cut = cut;
        TICKETS.put(target.getUUID(), ticket);
        var lastHit = INITIAL_HITS.get(living);
        if (lastHit == null || now - lastHit >= INITIAL_HIT_INTERVAL_TICKS || now < lastHit) {
            INITIAL_HITS.put(living, now);
            AeromanipSuffocationRuntime.apply(owner, living, AeromanipSuffocationRuntime.CAVITATION_INITIAL_DELTA);
            applyHit(owner, living, INITIAL_DAMAGE, false, cutPlane, SkillSounds.TURBULENT_CAVITATION_POP);
        }
    }

    static float damageForDistance(double distance) {
        if (!Double.isFinite(distance) || distance <= 0.0) return 0.0f;
        var steps = Math.floor((distance + 1.0e-9) / DISTANCE_PER_DAMAGE_STEP);
        return (float) Math.min(Float.MAX_VALUE, steps * DAMAGE_PER_DISTANCE_STEP);
    }

    static float settlementDamage(double distance, double collisionSpeed, double blockedDistance) {
        var distanceDamage = damageForDistance(distance);
        var collisionDamage = Double.isFinite(collisionSpeed)
                ? Math.max(0.0, collisionSpeed)
                : 0.0;
        var blockedDamage = Double.isFinite(blockedDistance)
                ? Math.max(0.0, blockedDistance) * DAMAGE_PER_BLOCKED_BLOCK
                : 0.0;
        return (float) Math.min(MAX_SETTLEMENT_DAMAGE, distanceDamage + collisionDamage + blockedDamage);
    }

    static double blockedDisplacement(Vec3 requestedVelocity, Vec3 actualMovement, Vec3 airflowDelta) {
        if (!finite(requestedVelocity) || !finite(actualMovement) || !finite(airflowDelta)
                || airflowDelta.lengthSqr() <= MOTION_EPSILON_SQUARED) return 0.0;
        var direction = airflowDelta.normalize();
        if (actualMovement.dot(direction) > Math.sqrt(MOTION_EPSILON_SQUARED)) return 0.0;
        return Math.max(0.0, requestedVelocity.dot(direction));
    }

    static int armorWearForDistance(double distance, int milestone) {
        if (!Double.isFinite(distance) || distance <= 0.0) return 0;
        var perBlock = milestone >= 2 ? 18.0 : 12.0;
        return Math.clamp((int) Math.ceil(distance * perBlock), 1, milestone >= 3 ? 64 : 40);
    }

    static double collisionSpeed(
            Vec3 requestedVelocity,
            Vec3 actualMovement,
            Vec3 airflowDelta,
            boolean horizontalCollision,
            boolean verticalCollision
    ) {
        if ((!horizontalCollision && !verticalCollision)
                || !finite(requestedVelocity) || !finite(actualMovement)
                || !finite(airflowDelta) || airflowDelta.lengthSqr() <= MOTION_EPSILON_SQUARED) {
            return 0.0;
        }
        var blockedVelocity = new Vec3(
                horizontalCollision ? requestedVelocity.x - actualMovement.x : 0.0,
                verticalCollision ? requestedVelocity.y - actualMovement.y : 0.0,
                horizontalCollision ? requestedVelocity.z - actualMovement.z : 0.0
        );
        return Math.max(0.0, blockedVelocity.dot(airflowDelta.normalize()));
    }

    @SubscribeEvent
    public static void onEntityTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof LivingEntity target)
                || !(target.level() instanceof ServerLevel level)) return;
        var ticket = TICKETS.get(target.getUUID());
        if (ticket == null) return;
        var now = level.getGameTime();
        if (ticket.expiresAt < now || !ticket.dimension.equals(level.dimension())) {
            TICKETS.remove(target.getUUID(), ticket);
            return;
        }
        var owner = level.getServer().getPlayerList().getPlayer(ticket.ownerId);
        var skill = Skills.TURBULENT_CAVITATION.get();
        if (owner == null || owner.level() != level || !owner.isAlive() || !skill.isEnabled(owner)
                || !AeromanipTargeting.canAffectNegatively(owner, target)) {
            TICKETS.remove(target.getUUID(), ticket);
            return;
        }

        var current = target.position();
        var movement = current.subtract(ticket.lastPosition);
        ticket.lastPosition = current;
        if (finite(movement)) ticket.accumulatedDistance += movement.length();
        var blockedDistance = blockedDisplacement(ticket.requestedVelocity, movement, ticket.airflowDelta);
        if (blockedDistance > 0.0) {
            ticket.blockedDistance += blockedDistance;
        } else {
            ticket.collisionSpeed = Math.max(ticket.collisionSpeed, collisionSpeed(
                    ticket.requestedVelocity,
                    movement,
                    ticket.airflowDelta,
                    target.horizontalCollision,
                    target.verticalCollision
            ));
        }
        ticket.clearAppliedMotion();
        if (now < ticket.nextSettlementAt) return;

        var accumulatedDistance = ticket.accumulatedDistance;
        var baseDamage = settlementDamage(accumulatedDistance, ticket.collisionSpeed, ticket.blockedDistance);
        if (baseDamage > 0.0f) {
            AeromanipSuffocationRuntime.apply(owner, target,
                    AeromanipSuffocationRuntime.cavitationSettlementDelta(baseDamage));
        }
        if (applyHit(owner, target, baseDamage, ticket.collisionSpeed > 0.0 || ticket.blockedDistance > 0.0,
                ticket.cut == null || baseDamage <= 0.0f ? null : ticket.cut.at(current))) {
            damageArmor(target, armorWearForDistance(
                    accumulatedDistance - distanceRemainder(accumulatedDistance),
                    skill.getEffectiveProficiencyMilestone(owner)));
        }
        ticket.accumulatedDistance = distanceRemainder(accumulatedDistance);
        ticket.collisionSpeed = 0.0;
        ticket.blockedDistance = 0.0;
        ticket.nextSettlementAt = now + SETTLEMENT_INTERVAL_TICKS;
    }

    static double distanceRemainder(double distance) {
        if (!Double.isFinite(distance) || distance <= 0.0) return 0.0;
        return Math.clamp(distance - Math.floor((distance + 1.0e-9) / DISTANCE_PER_DAMAGE_STEP)
                * DISTANCE_PER_DAMAGE_STEP, 0.0, DISTANCE_PER_DAMAGE_STEP);
    }

    public static boolean applyHit(ServerPlayer owner, LivingEntity target, float baseDamage, boolean collision) {
        return applyHit(owner, target, baseDamage, collision, null);
    }

    private static boolean applyHit(ServerPlayer owner, LivingEntity target, float baseDamage,
                                    boolean collision, @Nullable CutPlane cutPlane) {
        var sound = collision ? SkillSounds.TURBULENT_CAVITATION_BASH : SkillSounds.TURBULENT_CAVITATION_WEAR;
        return applyHit(owner, target, baseDamage, collision, cutPlane, sound);
    }

    private static boolean applyHit(ServerPlayer owner, LivingEntity target, float baseDamage,
                                    boolean collision, @Nullable CutPlane cutPlane, SkillSound sound) {
        if (owner == null || target == null || owner.level() != target.level()
                || !Float.isFinite(baseDamage) || baseDamage <= 0.0f
                || !AeromanipTargeting.canAffectNegatively(owner, target)) return false;
        var skill = Skills.TURBULENT_CAVITATION.get();
        // The damage pipeline applies the skill's configured damage multiplier centrally.
        var damage = baseDamage
                * AbilitySystemServer.getSystem(owner).getPlayerDamageMultiplier(owner.getUUID());
        if (!Float.isFinite(damage) || damage <= 0.0f) return false;
        var source = SkillDamageSource.of(owner, skill);
        var applied = cutPlane == null
                ? SkillDamageUtil.applyDirect(owner.serverLevel(), target, source, damage)
                : EntityCutEffects.apply(target, cutPlane,
                        () -> SkillDamageUtil.applyDirect(owner.serverLevel(), target, source, damage));
        if (!applied) return false;
        var center = target.position().add(0.0, target.getBbHeight() * 0.5, 0.0);
        AeromanipVfx.burst(owner.serverLevel(), center, collision ? 1.2 : 0.65);
        if (collision) AeromanipVfx.ring(owner.serverLevel(), center, 1.4);
        sound.pulse(owner, center, 3);
        return true;
    }

    private static void damageArmor(LivingEntity target, int amount) {
        AbilityCategories.AEROMANIP.get().damageEquipment(target, amount, false);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        var now = event.getServer().overworld().getGameTime();
        TICKETS.values().removeIf(ticket -> ticket.expiresAt < now);
    }

    private static boolean finite(Vec3 value) {
        return value != null
                && Double.isFinite(value.x)
                && Double.isFinite(value.y)
                && Double.isFinite(value.z);
    }

    record DisplacementCut(CutPlane plane, Vec3 impactPosition) {
        CutPlane at(Vec3 position) {
            return new CutPlane(plane.point().add(position.subtract(impactPosition)), plane.normal());
        }
    }

    private static final class Ticket {
        private final UUID ownerId;
        private final ResourceKey<Level> dimension;
        private Vec3 lastPosition;
        private long expiresAt;
        private long nextSettlementAt;
        private double accumulatedDistance;
        private double collisionSpeed;
        private double blockedDistance;
        private Vec3 requestedVelocity = Vec3.ZERO;
        private Vec3 airflowDelta = Vec3.ZERO;
        private @Nullable DisplacementCut cut;

        private Ticket(
                UUID ownerId,
                ResourceKey<Level> dimension,
                Vec3 lastPosition,
                long expiresAt,
                long nextSettlementAt
        ) {
            this.ownerId = ownerId;
            this.dimension = dimension;
            this.lastPosition = lastPosition;
            this.expiresAt = expiresAt;
            this.nextSettlementAt = nextSettlementAt;
        }

        private void recordAppliedMotion(Vec3 previousVelocity, Vec3 appliedVelocity) {
            requestedVelocity = appliedVelocity;
            var delta = appliedVelocity.subtract(previousVelocity);
            if (delta.lengthSqr() > MOTION_EPSILON_SQUARED) airflowDelta = airflowDelta.add(delta);
        }

        private void clearAppliedMotion() {
            requestedVelocity = Vec3.ZERO;
            airflowDelta = Vec3.ZERO;
        }
    }
}
