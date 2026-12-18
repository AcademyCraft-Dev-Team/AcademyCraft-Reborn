package org.academy.internal.server.ability;

import org.academy.api.server.ability.VectorGuardActions;
import java.util.List;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.server.ability.accelerator.ExternalStatusFilter.Status;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.reflection.ActorVectorReflection;
import org.academy.internal.common.ability.accelerator.skills.lv3.VectorDeviation;
import org.academy.internal.common.ability.accelerator.skills.lv4.ReflectionFilter;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;

public final class VectorDefenseProtection {
    private VectorDefenseProtection() {
    }

    public static boolean usesFilterBackedProtection(ServerPlayer player) {
        if (player == null) return false;
        return VectorReflection.Server.isActive(player)
                || VectorDeviation.Server.usesFullHealthProtection(player)
                && Skills.REFLECTION_FILTER.get().isEnabled(player);
    }

    public static boolean blocksEffect(LivingEntity target, MobEffectInstance effect) {
        return ActorVectorReflection.blocksEffect(target, effect) || target instanceof ServerPlayer player && usesFilterBackedProtection(player)
                && ReflectionFilter.shouldReflectEffect(player, effect) || guardBlocksEffect(target, effect);
    }

    public static boolean guardBlocksEffect(LivingEntity target, MobEffectInstance effect) {
        return VectorGuardActionsBinding.blocksWithCasterFilter(target, data -> !ReflectionFilter.shouldAcceptEffect(data, effect));
    }

    public static boolean blocksExternalStatus(LivingEntity target, Status status) {
        return ActorVectorReflection.blocksFilter(target, data -> ReflectionFilter.shouldBlockExternalStatus(data, status))
                || target instanceof ServerPlayer player && usesExternalFilter(player)
                && ReflectionFilter.shouldBlockExternalStatus(player, status)
                || VectorGuardActionsBinding.blocksWithCasterFilter(target, data -> ReflectionFilter.shouldBlockExternalStatus(data, status));
    }

    public static boolean blocksExternalField(LivingEntity target, String fieldId) {
        return ActorVectorReflection.blocksFilter(target, data -> data.isExternalFieldBlocked(fieldId))
                || target instanceof ServerPlayer player && usesExternalFilter(player)
                && ReflectionFilter.Server.getOrCreateData(player).isExternalFieldBlocked(fieldId)
                || VectorGuardActionsBinding.blocksWithCasterFilter(target, data -> data.isExternalFieldBlocked(fieldId));
    }

    private static boolean usesExternalFilter(ServerPlayer player) {
        return player.level().getServer().isSameThread()
                && Skills.REFLECTION_FILTER.get().isEnabled(player) && VectorReflection.Server.isActive(player);
    }

    public static List<String> externalFieldRules(ServerPlayer player) {
        if (!usesExternalFilter(player)) return List.of();
        return Skills.REFLECTION_FILTER.get().getRuntimeData(player).orElse(null) instanceof ReflectionFilter.Data data
                ? data.getBlacklist() : List.of();
    }
}
