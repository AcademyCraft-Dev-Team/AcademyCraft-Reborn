package org.academy.internal.server.damage;

import net.minecraft.world.entity.LivingEntity;
import org.academy.api.server.ability.VectorGuardActions;
import org.academy.internal.server.damage.DefenseFeedbackSuppressionRuntime;

public final class DefenseFeedbackSuppression {
    public static final int DEFAULT_TICKS = 2;

    private DefenseFeedbackSuppression() {
    }

    public static void suppress(LivingEntity subject) {
        suppress(subject, DEFAULT_TICKS);
    }

    public static void suppress(LivingEntity subject, int ticks) {
        DefenseFeedbackSuppressionRuntime.suppress(subject, ticks);
    }

    public static boolean isSuppressed(LivingEntity subject) {
        return DefenseFeedbackSuppressionRuntime.isSuppressed(subject);
    }

    public static boolean isHurtFeedbackSuppressed(LivingEntity subject) {
        return isSuppressed(subject) || VectorGuardActions.suppressesHurtFeedback(subject);
    }

    public static void clear(LivingEntity subject) {
        DefenseFeedbackSuppressionRuntime.clear(subject);
    }
}
