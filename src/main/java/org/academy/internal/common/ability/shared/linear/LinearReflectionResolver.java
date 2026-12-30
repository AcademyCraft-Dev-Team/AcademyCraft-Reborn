package org.academy.internal.common.ability.shared.linear;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.academy.internal.common.ability.accelerator.reflection.ActorVectorReflection;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.util.ViewTargetScanner;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.accelerator.skills.lv3.VectorDeviation;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.ability.electromaster.skills.lv4.ElectromagneticShield;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.world.damagesource.ReflectedSkillDamageSource;
import org.academy.internal.server.ability.HostileTargetRuntime;
import org.jspecify.annotations.Nullable;

import java.util.Comparator;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Function;
import java.util.function.Predicate;

public final class LinearReflectionResolver {
    public static final double RETURN_EPSILON = 1.0E-4;

    private LinearReflectionResolver() {
    }

    public static ResolvedLinearAttack resolve(
            ServerLevel level,
            LinearSegment segment,
            LinearAttackPayload payload
    ) {
        var candidate = findCandidate(level, segment, payload);
        if (candidate.isEmpty() || !tryActivate(candidate.get())) {
            return ResolvedLinearAttack.unreflected(segment);
        }
        var reflector = candidate.get();
        if (reflector.mode() == LinearReflectionCandidate.Mode.REFLECTION && !(reflector.reflector() instanceof ServerPlayer)) {
            HostileTargetRuntime.recordPlayerAttack(payload.outgoingDamageSource(), reflector.reflector());
        }
        return createReflected(segment, reflector);
    }

    public static Optional<LinearReflectionCandidate> findCandidate(
            ServerLevel level,
            LinearSegment segment,
            LinearAttackPayload payload
    ) {
        return findCandidateWithMode(level, segment, payload, entity -> {
            if (!(entity instanceof ServerPlayer player)) return ActorVectorReflection.active(entity)
                    ? LinearReflectionCandidate.Mode.REFLECTION : null;
            if (VectorReflection.Server.isActive(player)) {
                return LinearReflectionCandidate.Mode.REFLECTION;
            }
            if (VectorDeviation.Server.isActive(player)) {
                return LinearReflectionCandidate.Mode.REFRACTION;
            }
            if (payload.skill().getCategory() == AbilityCategories.MELTDOWNER.get()
                    && ElectromagneticShield.Server.isActive(player)) {
                return LinearReflectionCandidate.Mode.ELECTROMAGNETIC_SHIELD_REFRACTION;
            }
            if (player.getExistingData(AttachmentTypes.LIGHT_SHIELD_ACTIVE.get()).orElse(false)) {
                return LinearReflectionCandidate.Mode.LIGHT_SHIELD_REFRACTION;
            }
            return null;
        });
    }

    public static Optional<LinearReflectionCandidate> findCandidate(
            ServerLevel level,
            LinearSegment segment,
            LinearAttackPayload payload,
            Predicate<ServerPlayer> reflectionEligibility
    ) {
        return findCandidateWithMode(level, segment, payload, player ->
                player instanceof ServerPlayer defender && reflectionEligibility != null && reflectionEligibility.test(defender)
                        ? LinearReflectionCandidate.Mode.REFLECTION
                        : null
        );
    }

    private static Optional<LinearReflectionCandidate> findCandidateWithMode(
            @Nullable ServerLevel level,
            @Nullable LinearSegment segment,
            @Nullable LinearAttackPayload payload,
            Function<LivingEntity, LinearReflectionCandidate.@Nullable Mode> modeResolver
    ) {
        if (level == null || segment == null || payload == null || !segment.isFinite()) {
            return Optional.empty();
        }
        if (payload.outgoingDamageSource() instanceof ReflectedSkillDamageSource) {
            return Optional.empty();
        }

        var radius = payload.radius();
        return ViewTargetScanner.scan(
                        level,
                        LivingEntity.class,
                        segment.start(),
                        segment.direction(),
                        segment.length(),
                        ViewTargetScanner.inflatedAabbSegment(radius),
                        player -> payload.canTarget(player, false, null)
                                && modeResolver.apply(player) != null
                ).stream()
                .map(player -> createCandidate(
                        segment,
                        radius,
                        payload,
                        player,
                        modeResolver.apply(player)
                ))
                .flatMap(Optional::stream)
                .min(Comparator.comparingDouble(LinearReflectionCandidate::expandedEntryProgress));
    }

    public static boolean tryActivate(@Nullable LinearReflectionCandidate candidate) {
        if (candidate == null) return false;
        return switch (candidate.mode()) {
            case REFLECTION -> candidate.reflector() instanceof ServerPlayer player ? VectorReflection.Server.tryReflectLinearAttack(
                    player,
                    candidate.expectedDamage(),
                    candidate.mirrorPoint(),
                    candidate.incomingDirection()
            ) : ActorVectorReflection.linear(candidate.reflector(), candidate.expectedDamage());
            case REFRACTION -> candidate.reflector() instanceof ServerPlayer player && VectorDeviation.Server.tryRefractLinearAttack(
                    player,
                    candidate.expectedDamage(),
                    candidate.mirrorPoint(),
                    candidate.incomingDirection()
            );
            case ELECTROMAGNETIC_SHIELD_REFRACTION -> candidate.reflector() instanceof ServerPlayer player && ElectromagneticShield.Server.isActive(player);
            case LIGHT_SHIELD_REFRACTION -> candidate.reflector().getExistingData(AttachmentTypes.LIGHT_SHIELD_ACTIVE.get()).orElse(false);
        };
    }

    public static ResolvedLinearAttack createReflected(
            LinearSegment original,
            LinearReflectionCandidate candidate
    ) {
        Objects.requireNonNull(original, "original");
        Objects.requireNonNull(candidate, "candidate");
        if (!original.isFinite()) return ResolvedLinearAttack.unreflected(original);
        var mirrorPoint = candidate.mirrorPoint();
        var returned = switch (candidate.mode()) {
            case REFLECTION -> fullRangeReturnSegment(original, mirrorPoint);
            case REFRACTION -> fullRangeRefractedSegment(
                    original,
                    mirrorPoint,
                    VectorDeviation.refractedDirection(
                            candidate.reflector().getLookAngle(),
                            candidate.incomingDirection()
                    )
            );
            case ELECTROMAGNETIC_SHIELD_REFRACTION -> fullRangeRefractedSegment(
                    original, mirrorPoint, randomShieldDirection(candidate.reflector())
            );
            case LIGHT_SHIELD_REFRACTION -> fullRangeRefractedSegment(
                    original, mirrorPoint, randomSideDirection(candidate.reflector())
            );
        };
        if (returned.isEmpty()) return ResolvedLinearAttack.unreflected(original);
        var outbound = new LinearSegment(original.start(), mirrorPoint);
        return ResolvedLinearAttack.reflected(original, outbound, returned.get(), candidate);
    }

    static Vec3 fullRangeReturnEnd(@Nullable LinearSegment original, Vec3 mirrorPoint) {
        if (original == null || mirrorPoint == null || !original.isFinite()) return mirrorPoint;
        return mirrorPoint.subtract(original.direction().scale(original.length()));
    }

    static Optional<LinearSegment> fullRangeReturnSegment(@Nullable LinearSegment original, Vec3 mirrorPoint) {
        if (original == null || !original.isFinite() || isInvalidVector(mirrorPoint)) return Optional.empty();
        var incoming = original.direction();
        var returnStart = mirrorPoint;
        if (mirrorPoint.distanceToSqr(original.start()) > RETURN_EPSILON * RETURN_EPSILON) {
            returnStart = mirrorPoint.subtract(incoming.scale(RETURN_EPSILON));
        }
        return Optional.of(new LinearSegment(returnStart, fullRangeReturnEnd(original, mirrorPoint)));
    }

    static Optional<LinearSegment> fullRangeRefractedSegment(
            @Nullable LinearSegment original,
            Vec3 mirrorPoint,
            Vec3 refractedDirection
    ) {
        if (original == null
                || !original.isFinite()
                || isInvalidVector(mirrorPoint)
                || isInvalidVector(refractedDirection)
                || refractedDirection.lengthSqr() < 1.0E-12) {
            return Optional.empty();
        }
        var direction = refractedDirection.normalize();
        var start = mirrorPoint.add(direction.scale(RETURN_EPSILON));
        var end = mirrorPoint.add(direction.scale(original.length()));
        return Optional.of(new LinearSegment(start, end));
    }

    private static Vec3 randomShieldDirection(LivingEntity player) {
        var random = player.getRandom();
        var yaw = random.nextDouble() * Mth.TWO_PI;
        var y = random.nextDouble() * 0.7 - 0.2;
        return new Vec3(Mth.cos(yaw), y, Mth.sin(yaw)).normalize();
    }

    private static Vec3 randomSideDirection(LivingEntity player) {
        var look = player.getLookAngle().normalize();
        var right = look.cross(new Vec3(0, 1, 0));
        if (right.lengthSqr() <= 1.0e-8) right = new Vec3(1, 0, 0);
        else right = right.normalize();
        if (player.getRandom().nextBoolean()) right = right.scale(-1);
        return right.scale(0.94).add(look.scale(0.34)).normalize();
    }

    static Optional<LinearReflectionCandidate> createCandidate(
            LinearSegment segment,
            float radius,
            LinearAttackPayload payload,
            LivingEntity player,
            LinearReflectionCandidate.@Nullable Mode mode
    ) {
        if (mode == null) return Optional.empty();
        var expandedEntry = intersectionProgress(segment.start(), segment.end(),
                player.getBoundingBox().inflate(radius));
        if (expandedEntry.isEmpty()) return Optional.empty();

        var actualEntry = intersectionProgress(segment.start(), segment.end(), player.getBoundingBox());
        var visualProgress = actualEntry.isPresent()
                ? actualEntry.getAsDouble()
                : projectedProgress(segment.start(), segment.end(), player.getBoundingBox().getCenter());
        var mirrorPoint = segment.pointAt(visualProgress);
        var damage = payload.damage(player);
        if (!(damage > 0.0f) || !Float.isFinite(damage)) return Optional.empty();
        return Optional.of(new LinearReflectionCandidate(
                player,
                mirrorPoint,
                visualProgress,
                expandedEntry.getAsDouble(),
                damage,
                segment.direction(),
                mode
        ));
    }

    public static OptionalDouble intersectionProgress(Vec3 start, Vec3 end, AABB bounds) {
        return ViewTargetScanner.intersectionProgress(start, end, bounds);
    }

    static double projectedProgress(Vec3 start, Vec3 end, Vec3 point) {
        if (isInvalidVector(start) || isInvalidVector(end) || isInvalidVector(point)) return 0.0;
        var direction = end.subtract(start);
        var lengthSqr = direction.lengthSqr();
        if (!(lengthSqr > 1.0E-12) || !Double.isFinite(lengthSqr)) return 0.0;
        return Mth.clamp(point.subtract(start).dot(direction) / lengthSqr, 0.0, 1.0);
    }

    private static boolean isInvalidVector(@Nullable Vec3 value) {
        return value == null
                || !Double.isFinite(value.x)
                || !Double.isFinite(value.y)
                || !Double.isFinite(value.z);
    }
}
