package org.academy.api.common.entitycontrol;

import net.minecraft.world.entity.LivingEntity;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

public final class MentalPerceptionApi {

    public interface Backend {
        PerceptionDecision decision(LivingEntity observer, LivingEntity target);
    }

    private static volatile @Nullable Backend backend;

    private MentalPerceptionApi() {
    }

    public static void registerBackend(Backend backend) {
        MentalPerceptionApi.backend = Objects.requireNonNull(backend);
    }

    public static PerceptionDecision perceptionDecision(LivingEntity observer, LivingEntity target) {
        var current = backend;
        return current == null ? PerceptionDecision.PASS : current.decision(observer, target);
    }

    public static boolean canPerceive(LivingEntity observer, LivingEntity target) {
        return perceptionDecision(observer, target) != PerceptionDecision.HIDDEN;
    }

}
