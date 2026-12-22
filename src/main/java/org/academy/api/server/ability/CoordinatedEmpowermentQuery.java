package org.academy.api.server.ability;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Public query surface for Mentalout Coordinated Empowerment &amp; Wide-Area Empowerment.
 * Allows category runtimes (Electromaster, Meltdowner, Teleport, Aeromanip, Accelerator, etc.)
 * to inspect active synergy links without coupling directly to Mentalout internals.
 */
public final class CoordinatedEmpowermentQuery {
    public interface Provider {
        @Nullable ServerPlayer coordinatorOf(LivingEntity target);

        @Nullable LivingEntity coordinatedTargetOf(ServerPlayer coordinator);

        boolean isCoordinatedAlly(ServerPlayer player, LivingEntity candidate);

        boolean isHostileToCoordinatedPair(ServerPlayer empoweredPlayer, LivingEntity candidate);

        List<LivingEntity> hostileTargetsForCoordinatedPair(ServerPlayer empoweredPlayer, double range, int limit);

        boolean hasCoordinatorPainSuppression(LivingEntity target);

        boolean tryTriggerSharedFlashing(ServerPlayer coordinator, LivingEntity attacker);
    }

    private static volatile @Nullable Provider provider;

    private CoordinatedEmpowermentQuery() {
    }

    public static void install(Provider implementation) {
        provider = Objects.requireNonNull(implementation);
    }

    public static @Nullable ServerPlayer coordinatorOf(@Nullable LivingEntity target) {
        var current = provider;
        return current == null || target == null ? null : current.coordinatorOf(target);
    }

    public static @Nullable LivingEntity coordinatedTargetOf(@Nullable ServerPlayer coordinator) {
        var current = provider;
        return current == null || coordinator == null ? null : current.coordinatedTargetOf(coordinator);
    }

    public static boolean isCoordinated(@Nullable LivingEntity target) {
        return coordinatorOf(target) != null;
    }

    public static boolean isCoordinatedAlly(@Nullable ServerPlayer player, @Nullable LivingEntity candidate) {
        var current = provider;
        return current != null && player != null && candidate != null && current.isCoordinatedAlly(player, candidate);
    }

    public static boolean isHostileToCoordinatedPair(@Nullable ServerPlayer empoweredPlayer, @Nullable LivingEntity candidate) {
        var current = provider;
        return current != null && empoweredPlayer != null && candidate != null
                && current.isHostileToCoordinatedPair(empoweredPlayer, candidate);
    }

    public static List<LivingEntity> hostileTargetsForCoordinatedPair(@Nullable ServerPlayer empoweredPlayer, double range, int limit) {
        var current = provider;
        return current == null || empoweredPlayer == null ? List.of()
                : current.hostileTargetsForCoordinatedPair(empoweredPlayer, range, limit);
    }

    public static boolean hasCoordinatorPainSuppression(@Nullable LivingEntity target) {
        var current = provider;
        return current != null && target != null && current.hasCoordinatorPainSuppression(target);
    }
}
