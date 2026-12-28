package org.academy.api.server.ability;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.server.ability.accelerator.ExternalStatusFilter.Status;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.reflection.ActorVectorReflection;
import org.academy.internal.common.ability.accelerator.skills.lv3.VectorDeviation;
import org.academy.internal.common.ability.accelerator.skills.lv4.ReflectionFilter;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.jspecify.annotations.Nullable;

/** Shared admission for filter-backed vector defense. */
public final class VectorDefenseProtection {
    private VectorDefenseProtection() {
    }

    /**
     * True when the player's vector defense should behave like full reflection for effect
     * protection: reflection is active, or deviation reached full proficiency while the
     * reflection filter is enabled.
     */
    public static boolean usesFilterBackedProtection(@Nullable ServerPlayer player) {
        if (player == null) return false;
        return VectorReflection.Server.isActive(player)
                || VectorDeviation.Server.usesFullHealthProtection(player)
                && Skills.REFLECTION_FILTER.get().isEnabled(player);
    }

    public static boolean blocksEffect(LivingEntity target, MobEffectInstance effect) {
        return ActorVectorReflection.blocksEffect(target, effect) || target instanceof ServerPlayer player && usesFilterBackedProtection(player)
                && ReflectionFilter.shouldReflectEffect(player, effect) || guardBlocksEffect(target, effect);
    }

    static boolean guardBlocksEffect(LivingEntity target, MobEffectInstance effect) {
        return VectorGuardActions.blocksWithCasterFilter(target, data -> !ReflectionFilter.shouldAcceptEffect(data, effect));
    }

    public static boolean blocksExternalStatus(LivingEntity target, Status status) {
        return ActorVectorReflection.blocksFilter(target, data -> ReflectionFilter.shouldBlockExternalStatus(data, status))
                || target instanceof ServerPlayer player && usesExternalFilter(player)
                && ReflectionFilter.shouldBlockExternalStatus(player, status)
                || VectorGuardActions.blocksWithCasterFilter(target, data -> ReflectionFilter.shouldBlockExternalStatus(data, status));
    }

    /** Evaluates a field that has already been resolved on the target's own storage. */
    public static boolean blocksExternalField(LivingEntity target, String fieldId) {
        return ActorVectorReflection.blocksFilter(target, data -> data.isExternalFieldBlocked(fieldId))
                || target instanceof ServerPlayer player && usesExternalFilter(player)
                && ReflectionFilter.Server.getOrCreateData(player).isExternalFieldBlocked(fieldId)
                || VectorGuardActions.blocksWithCasterFilter(target, data -> data.isExternalFieldBlocked(fieldId));
    }

    private static boolean usesExternalFilter(ServerPlayer player) {
        return player.level().getServer().isSameThread()
                && Skills.REFLECTION_FILTER.get().isEnabled(player) && VectorReflection.Server.isActive(player);
    }
}
