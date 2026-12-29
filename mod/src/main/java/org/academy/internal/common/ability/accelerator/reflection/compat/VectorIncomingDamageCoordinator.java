package org.academy.internal.common.ability.accelerator.reflection.compat;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import org.academy.internal.common.ability.accelerator.skills.lv3.VectorDeviation;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.world.damagesource.VectorRedirectedDamageSourceInfo;
import org.jspecify.annotations.Nullable;

public final class VectorIncomingDamageCoordinator {
    private VectorIncomingDamageCoordinator() {
    }

    public static VectorIncomingDamageResult interceptVectorDefense(
            ServerPlayer defender,
            DamageSource source,
            float damage
    ) {
        var reflection = interceptReflection(defender, source, damage);
        return reflection.handled() ? reflection : interceptReduction(defender, source, damage);
    }

    public static VectorIncomingDamageResult interceptReflection(
            @Nullable ServerPlayer defender,
            @Nullable DamageSource source,
            float damage
    ) {
        if (defender == null || source == null) {
            return VectorIncomingDamageResult.passThrough(damage);
        }
        if (VectorRedirectedDamageSourceInfo.isRedirected(source)) {
            return VectorIncomingDamageResult.passThrough(damage);
        }
        if (isAnomalousDamage(damage)) {
            return VectorReflection.Server.reflectAnomalousDamage(defender, source, damage)
                    ? VectorIncomingDamageResult.fullRedirect()
                    : VectorIncomingDamageResult.passThrough(damage);
        }
        if (!(damage > 0.0f)) return VectorIncomingDamageResult.passThrough(damage);
        if (!VectorReflection.Server.isActive(defender)) {
            VectorReflection.Server.deactivateUnavailableProtection(defender);
            return VectorIncomingDamageResult.passThrough(damage);
        }
        if (!VectorReflection.Server.shouldReflection(defender, source)) {
            return VectorIncomingDamageResult.passThrough(damage);
        }
        var classified = VectorExternalAttackClassifier.classify(defender, source, damage).orElse(null);
        if (VectorExternalInterceptionService.tryFullReflection(classified)) {
            return VectorIncomingDamageResult.fullRedirect();
        }
        return VectorReflection.Server.applyPartialReflection(
                defender,
                defender.serverLevel(),
                source,
                damage
        );
    }

    public static VectorIncomingDamageResult interceptReduction(
            @Nullable ServerPlayer defender,
            @Nullable DamageSource source,
            float damage
    ) {
        if (defender == null || source == null) {
            return VectorIncomingDamageResult.passThrough(damage);
        }
        if (isAnomalousDamage(damage)) {
            return VectorDeviation.Server.absorbAnomalousDamage(defender, source, damage)
                    ? VectorIncomingDamageResult.fullRedirect()
                    : VectorIncomingDamageResult.passThrough(damage);
        }
        if (!(damage > 0.0f)) return VectorIncomingDamageResult.passThrough(damage);
        if (!VectorDeviation.Server.canRefractSource(defender, source)) {
            return VectorIncomingDamageResult.passThrough(damage);
        }
        if (!VectorDeviation.Server.isActive(defender)) {
            return VectorIncomingDamageResult.passThrough(damage);
        }
        var classified = VectorExternalAttackClassifier.classify(defender, source, damage).orElse(null);
        if (VectorExternalInterceptionService.tryFullRefraction(classified)) {
            return VectorIncomingDamageResult.fullRedirect();
        }
        return VectorDeviation.Server.applyPartialReduction(defender, source, damage);
    }

    public static boolean isAnomalousDamage(float damage) {
        return damage < 0.0f || !Float.isFinite(damage);
    }
}
