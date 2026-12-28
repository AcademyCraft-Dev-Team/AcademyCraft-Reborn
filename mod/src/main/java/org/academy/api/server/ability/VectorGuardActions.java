package org.academy.api.server.ability;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.ability.program.PrecisionTarget;
import org.academy.api.server.ability.vector.VectorOperationAuthority;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;

public final class VectorGuardActions {
    private VectorGuardActions() {}

    public static final int DURATION_TICKS = 200;

    public static final double AREA_RADIUS = 24;

    public static final int MAXIMUM_DEFLECTIONS_PER_TICK = 4;

    public record Resolution(double health, double absorbed, double cost, boolean fullyAbsorbed) {}

    public record GuardImpact(LivingEntity target, Vec3 position, Resolution resolution) {}

    public interface Protection extends AbilityExecutionHandle {
        List<LivingEntity> subjects();
    }

    public static boolean suppressesHurtFeedback(LivingEntity target) {
        return provider().suppressesHurtFeedback(target);
    }

    public static boolean canRenewTargets(Protection protection) {
        return provider().canRenewTargets(protection);
    }

    public static @Nullable AbilityExecutionHandle renewTargets(Protection protection, Collection<LivingEntity> targets) {
        return provider().renewTargets(protection, targets);
    }

    public static @Nullable AbilityExecutionHandle renewTargets(Protection protection, Collection<LivingEntity> targets,
                                                                Map<LivingEntity, PrecisionTarget> bindings) {
        return provider().renewTargets(protection, targets, bindings);
    }

    public static Protection protectArea(AbilityActorContext actor, Predicate<LivingEntity> friendly,
                                         BooleanSupplier enabled, VectorOperationAuthority authority,
                                         Consumer<GuardImpact> impacts) {
        return provider().protectArea(actor, friendly, enabled, authority, impacts);
    }

    public static Protection protectTargets(AbilityActorContext actor, Collection<LivingEntity> targets,
                                            BooleanSupplier enabled, VectorOperationAuthority authority,
                                            Consumer<GuardImpact> impacts) {
        return provider().protectTargets(actor, targets, enabled, authority, impacts);
    }

    public static Protection protectTargets(AbilityActorContext actor, Collection<LivingEntity> targets,
                                            BooleanSupplier enabled, VectorOperationAuthority authority,
                                            Consumer<GuardImpact> impacts, Map<LivingEntity, PrecisionTarget> bindings) {
        return provider().protectTargets(actor, targets, enabled, authority, impacts, bindings);
    }

    public static AbilityExecutionHandle protect(AbilityActorContext actor, @Nullable LivingEntity ally,
                                                  Predicate<LivingEntity> friendly, VectorOperationAuthority authority,
                                                  Consumer<GuardImpact> impacts) {
        return provider().protect(actor, ally, friendly, authority, impacts);
    }

    public static boolean intercept(Projectile projectile) {
        return provider().intercept(projectile);
    }

    public static boolean intercept(Projectile projectile, LivingEntity target) {
        return provider().intercept(projectile, target);
    }

    public interface Provider {
        boolean suppressesHurtFeedback(LivingEntity target);
        boolean canRenewTargets(Protection protection);
        @Nullable AbilityExecutionHandle renewTargets(Protection protection, Collection<LivingEntity> targets);
        @Nullable AbilityExecutionHandle renewTargets(Protection protection, Collection<LivingEntity> targets,
                                                                Map<LivingEntity, PrecisionTarget> bindings);
        Protection protectArea(AbilityActorContext actor, Predicate<LivingEntity> friendly,
                                         BooleanSupplier enabled, VectorOperationAuthority authority,
                                         Consumer<GuardImpact> impacts);
        Protection protectTargets(AbilityActorContext actor, Collection<LivingEntity> targets,
                                            BooleanSupplier enabled, VectorOperationAuthority authority,
                                            Consumer<GuardImpact> impacts);
        Protection protectTargets(AbilityActorContext actor, Collection<LivingEntity> targets,
                                            BooleanSupplier enabled, VectorOperationAuthority authority,
                                            Consumer<GuardImpact> impacts, Map<LivingEntity, PrecisionTarget> bindings);
        AbilityExecutionHandle protect(AbilityActorContext actor, @Nullable LivingEntity ally,
                                                  Predicate<LivingEntity> friendly, VectorOperationAuthority authority,
                                                  Consumer<GuardImpact> impacts);
        boolean intercept(Projectile projectile);
        boolean intercept(Projectile projectile, LivingEntity target);
    }

    private static volatile @Nullable Provider provider;

    private static Provider provider() {
        return Objects.requireNonNull(provider, "VectorGuardActions has not been initialized");
    }

    public static synchronized void install(Provider implementation) {
        if (provider != null) throw new IllegalStateException("VectorGuardActions already initialized");
        provider = Objects.requireNonNull(implementation);
    }
}
