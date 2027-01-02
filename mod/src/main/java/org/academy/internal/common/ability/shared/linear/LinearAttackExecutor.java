package org.academy.internal.common.ability.shared.linear;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.damage.DamageComposition;
import org.academy.api.common.util.ViewTargetScanner;
import org.academy.internal.common.world.damagesource.CtaFriendlyFireWhitelist;
import org.academy.internal.common.world.damagesource.ReflectedSkillDamageSource;
import org.academy.internal.common.world.entity.EntityTypes;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.function.Predicate;

public final class LinearAttackExecutor {
    private LinearAttackExecutor() {
    }

    public static ExecutionResult execute(
            @Nullable ServerLevel level,
            @Nullable ResolvedLinearAttack attack,
            @Nullable LinearAttackPayload payload
    ) {
        if (level == null || attack == null || payload == null) return ExecutionResult.EMPTY;
        var outbound = executeOutbound(level, attack, payload);
        var returned = executeReturn(level, attack, payload, outbound);
        return new ExecutionResult(outbound.hits(), returned.hits());
    }

    public static SegmentExecutionResult executeOutbound(
            @Nullable ServerLevel level,
            @Nullable ResolvedLinearAttack attack,
            @Nullable LinearAttackPayload payload
    ) {
        if (level == null || attack == null || payload == null) return SegmentExecutionResult.EMPTY;
        var candidate = attack.reflectionCandidate().orElse(null);
        return new SegmentExecutionResult(executeSegment(
                level,
                attack.outbound(),
                payload,
                false,
                candidate == null ? null : candidate.reflector(),
                candidate == null ? null : candidate.reflector(),
                null
        ));
    }

    public static SegmentExecutionResult executeReturn(
            @Nullable ServerLevel level,
            @Nullable ResolvedLinearAttack attack,
            @Nullable LinearAttackPayload payload,
            @Nullable SegmentExecutionResult outboundResult
    ) {
        if (level == null || attack == null || payload == null || outboundResult == null) {
            return SegmentExecutionResult.EMPTY;
        }
        var candidate = attack.reflectionCandidate().orElse(null);
        var returnSegment = attack.returnSegment().orElse(null);
        if (candidate == null || returnSegment == null) return SegmentExecutionResult.EMPTY;

        var foldHits = new HashSet<Entity>();
        for (var target : outboundResult.hits()) {
            if (target.getBoundingBox()
                    .inflate(payload.radius() + LinearReflectionResolver.RETURN_EPSILON)
                    .contains(attack.mirrorPoint())) {
                foldHits.add(target);
            }
        }
        return new SegmentExecutionResult(executeSegment(
                level,
                returnSegment,
                payload,
                true,
                candidate.reflector(),
                null,
                foldHits
        ));
    }

    private static List<Entity> executeSegment(
            ServerLevel level,
            LinearSegment segment,
            LinearAttackPayload payload,
            boolean reflected,
            @Nullable LivingEntity reflector,
            @Nullable Entity excludedEntity,
            @Nullable Set<Entity> excludedFoldHits
    ) {
        if (!segment.hasFiniteCoordinates()) return List.of();
        var pointSegment = !(segment.lengthSqr() > 1.0E-12);
        var hits = new ArrayList<Entity>();
        var targetFilter = (Predicate<Entity>) entity ->
                entity.getType() != EntityTypes.HIGH_SPEED_ELECTRON_BEAM.get()
                        && entity.getType() != EntityTypes.EROSION_FRAGMENT.get()
                        && payload.canTarget(entity, reflected, reflector)
                        && (!reflected
                        || !(entity instanceof LivingEntity living)
                        || !(reflector instanceof ServerPlayer player)
                        || !CtaFriendlyFireWhitelist.shouldProtect(player, living));
        var candidates = ViewTargetScanner.scanOrdered(
                level,
                excludedEntity,
                Entity.class,
                segment.start(),
                pointSegment ? new Vec3(0.0, 1.0, 0.0) : segment.direction(),
                segment.length(),
                ViewTargetScanner.inflatedAabbSegment(payload.radius()),
                targetFilter
        );

        if (payload.preferPassengers()) candidates = passengersFirst(candidates);
        var segmentHits = new HashSet<Entity>();
        var source = reflected
                ? ReflectedSkillDamageSource.from(
                payload.outgoingDamageSource(), Objects.requireNonNull(reflector), payload.skill(), payload.attacker())
                : payload.outgoingDamageSource();
        for (var target : candidates) {
            if (!segmentHits.add(target)) continue;
            if (excludedFoldHits != null && excludedFoldHits.contains(target)) continue;
            if (!payload.contacts(target, segment)) continue;

            var damage = payload.damage(target);
            if (!(damage > 0.0f)) continue;
            var hurt = DamageComposition.hurt(
                    target, level, source, damage, payload.maximumHealthDamage(target));
            payload.afterHit(target, reflected, hurt, segment);
            hits.add(target);
        }
        return List.copyOf(hits);
    }

    private static List<Entity> passengersFirst(List<Entity> candidates) {
        var ordered = new ArrayList<>(candidates);
        for (var rider : candidates) {
            var vehicle = rider.getVehicle();
            if (vehicle == null) continue;
            var index = ordered.indexOf(vehicle);
            if (index >= 0 && index < ordered.indexOf(rider)) {
                ordered.remove(index);
                ordered.add(ordered.indexOf(rider) + 1, vehicle);
            }
        }
        return ordered;
    }

    public record ExecutionResult(List<Entity> outboundHits, List<Entity> returnHits) {
        private static final ExecutionResult EMPTY = new ExecutionResult(List.of(), List.of());

        public ExecutionResult {
            outboundHits = List.copyOf(outboundHits);
            returnHits = List.copyOf(returnHits);
        }
    }

    public record SegmentExecutionResult(List<Entity> hits) {
        private static final SegmentExecutionResult EMPTY = new SegmentExecutionResult(List.of());

        public SegmentExecutionResult {
            hits = List.copyOf(hits);
        }
    }
}
