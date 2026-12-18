package org.academy.internal.common.ability.shared.linear;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.Objects;

public record LinearReflectionCandidate(
        LivingEntity reflector,
        Vec3 mirrorPoint,
        double progress,
        double expandedEntryProgress,
        float expectedDamage,
        Vec3 incomingDirection,
        Mode mode
) {
    public LinearReflectionCandidate {
        Objects.requireNonNull(reflector, "reflector");
        Objects.requireNonNull(mirrorPoint, "mirrorPoint");
        Objects.requireNonNull(incomingDirection, "incomingDirection");
        Objects.requireNonNull(mode, "mode");
    }

    public ServerPlayer terrainActor(ServerPlayer shooter) {
        return reflector instanceof ServerPlayer player ? player : shooter;
    }

    public enum Mode {
        REFLECTION,
        REFRACTION,
        ELECTROMAGNETIC_SHIELD_REFRACTION,
        LIGHT_SHIELD_REFRACTION
    }
}
