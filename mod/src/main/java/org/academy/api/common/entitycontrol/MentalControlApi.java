package org.academy.api.common.entitycontrol;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public final class MentalControlApi {
    public interface Backend {
        ControlHandle apply(ControlRequest request);

        void registerAdapter(ResourceLocation id, int priority, MentalControlAdapter adapter);

        Optional<MentalControlAdapter> findAdapter(LivingEntity subject);

        Optional<MentalControlAdapter> findAdapter(LivingEntity subject, ControlCapability capability);

        ControlEvaluation evaluate(LivingEntity subject, ControlCapability capability);

        Optional<ControlInspection> inspect(LivingEntity subject, ControlCapability capability);

        Optional<ControlDirective> effectiveDirective(LivingEntity subject, ControlCapability capability);

        AttackDecision attackDecision(LivingEntity subject, LivingEntity target);

        AttackDecision allianceDecision(LivingEntity subject, LivingEntity target);

        boolean isHostilityAllowed(LivingEntity subject, Entity target);

        void enforceTargetWhitelist(Mob subject);

        boolean isBossCost(LivingEntity subject);

        long resistanceRemainingTicks(LivingEntity subject);

        boolean hasActiveControl(LivingEntity subject);

        ControlSnapshot snapshot(LivingEntity subject);

        boolean hasAiTakeover(LivingEntity subject);

        boolean isProtectedTarget(LivingEntity subject);

        void releaseBySubject(MinecraftServer server, UUID subjectId);

        void clearResistance(LivingEntity subject);

        void releaseByControllerSourceAndSubject(
                MinecraftServer server,
                UUID controllerId,
                ResourceLocation source,
                UUID subjectId
        );
    }

    private static volatile @Nullable Backend backend;

    private MentalControlApi() {
    }

    public static void registerBackend(Backend backend) {
        MentalControlApi.backend = Objects.requireNonNull(backend);
    }

    public static boolean isBackendRegistered() {
        return backend != null;
    }

    public static ControlHandle apply(ControlRequest request) {
        return requireBackend().apply(request);
    }

    public static void registerAdapter(ResourceLocation id, int priority, MentalControlAdapter adapter) {
        var current = backend;
        if (current != null) current.registerAdapter(id, priority, adapter);
    }

    public static Optional<MentalControlAdapter> findAdapter(LivingEntity subject) {
        var current = backend;
        return current == null ? Optional.empty() : current.findAdapter(subject);
    }

    public static Optional<MentalControlAdapter> findAdapter(
            LivingEntity subject,
            ControlCapability capability
    ) {
        var current = backend;
        return current == null ? Optional.empty() : current.findAdapter(subject, capability);
    }

    public static ControlEvaluation evaluate(LivingEntity subject, ControlCapability capability) {
        var current = backend;
        if (current == null) {
            return new ControlEvaluation(
                    capability,
                    ControlSupport.UNSUPPORTED,
                    ControlRejectionReason.NO_ADAPTER,
                    Optional.empty(),
                    0
            );
        }
        return current.evaluate(subject, capability);
    }

    public static Optional<ControlInspection> inspect(
            LivingEntity subject,
            ControlCapability capability
    ) {
        var current = backend;
        return current == null ? Optional.empty() : current.inspect(subject, capability);
    }

    public static boolean supports(LivingEntity subject, ControlCapability capability) {
        return evaluate(subject, capability).supported();
    }

    public static Optional<ControlDirective> effectiveDirective(
            LivingEntity subject,
            ControlCapability capability
    ) {
        var current = backend;
        return current == null ? Optional.empty() : current.effectiveDirective(subject, capability);
    }

    public static AttackDecision attackDecision(LivingEntity subject, LivingEntity target) {
        var current = backend;
        return current == null ? AttackDecision.PASS : current.attackDecision(subject, target);
    }

    public static AttackDecision allianceDecision(LivingEntity subject, LivingEntity target) {
        var current = backend;
        return current == null ? AttackDecision.PASS : current.allianceDecision(subject, target);
    }

    public static boolean isHostilityAllowed(LivingEntity subject, Entity target) {
        var current = backend;
        return current == null || current.isHostilityAllowed(subject, target);
    }

    public static void enforceTargetWhitelist(Mob subject) {
        var current = backend;
        if (current != null) current.enforceTargetWhitelist(subject);
    }

    public static boolean isBossCost(LivingEntity subject) {
        var current = backend;
        return current != null && current.isBossCost(subject);
    }

    public static long resistanceRemainingTicks(LivingEntity subject) {
        var current = backend;
        return current == null ? 0L : current.resistanceRemainingTicks(subject);
    }

    public static boolean hasMentalProtection(@Nullable LivingEntity subject) {
        var current = backend;
        return subject != null && !MentalImmunity.isSuppressed(subject)
                && ((current != null && current.isProtectedTarget(subject))
                || subject.getType().builtInRegistryHolder().is(MentalControlTags.RESISTANCE));
    }

    public static void suppressMentalProtection(LivingEntity subject) {
        MentalImmunity.suppress(subject);
    }

    public static boolean isMentalProtectionSuppressed(LivingEntity subject) {
        return MentalImmunity.isSuppressed(subject);
    }

    public static void restoreMentalProtection(LivingEntity subject) {
        MentalImmunity.restore(subject);
    }

    public static boolean hasActiveControl(LivingEntity subject) {
        var current = backend;
        return current != null && current.hasActiveControl(subject);
    }

    public static ControlSnapshot snapshot(LivingEntity subject) {
        var current = backend;
        if (current == null) {
            return new ControlSnapshot(subject.getUUID(), subject.level().getGameTime(), Map.of());
        }
        return current.snapshot(subject);
    }

    public static boolean hasAiTakeover(LivingEntity subject) {
        var current = backend;
        return current != null && current.hasAiTakeover(subject);
    }

    public static void releaseBySubject(@Nullable MinecraftServer server, UUID subjectId) {
        var current = backend;
        if (current != null && server != null) current.releaseBySubject(server, subjectId);
    }

    public static void clearResistance(LivingEntity subject) {
        var current = backend;
        if (current != null) current.clearResistance(subject);
    }

    public static void releaseByControllerSourceAndSubject(
            @Nullable MinecraftServer server,
            UUID controllerId,
            ResourceLocation source,
            UUID subjectId
    ) {
        var current = backend;
        if (current != null && server != null) {
            current.releaseByControllerSourceAndSubject(server, controllerId, source, subjectId);
        }
    }

    private static Backend requireBackend() {
        var current = backend;
        if (current == null) throw new IllegalStateException("Mental control backend is not registered");
        return current;
    }
}
