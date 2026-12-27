package org.academy.api.server.ability;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import org.academy.api.common.attribute.PlayerAttributes;
import org.academy.AcademyAbilityEffects;
import org.jspecify.annotations.Nullable;

import java.util.Map;

public final class EquipmentEffects {
    private EquipmentEffects() {
    }

    public static void setCpCapacity(ServerPlayer player, ResourceLocation source, float bonus) {
        player.serverLevel().getServer().getAcademyCraftServer().getAbilitySystemServer()
                .setPlayerEquipmentMaxCpBonus(player.getUUID(), source, bonus);
    }

    public static void setCpCapacities(ServerPlayer player, Map<ResourceLocation, Float> bonuses) {
        player.serverLevel().getServer().getAcademyCraftServer().getAbilitySystemServer()
                .setPlayerEquipmentMaxCpBonuses(player.getUUID(), bonuses);
    }

    public static void setPhysicalBoost(LivingEntity subject, ResourceLocation source, double muscle, double dexterity) {
        setModifier(subject.getAttribute(PlayerAttributes.MUSCLE_STRENGTH), source, muscle);
        setModifier(subject.getAttribute(PlayerAttributes.DEXTERITY), source, dexterity);
        if (subject instanceof ServerPlayer player) AcademyAbilityEffects.syncAttributes(player);
    }

    private static void setModifier(@Nullable AttributeInstance attribute, ResourceLocation source, double amount) {
        if (attribute == null) return;
        double safe = Double.isFinite(amount) ? Math.max(0, amount) : 0;
        var previous = attribute.getModifier(source);
        if (previous != null && Double.compare(previous.amount(), safe) == 0) return;
        attribute.removeModifier(source);
        if (safe > 0) attribute.addTransientModifier(new AttributeModifier(source, safe, AttributeModifier.Operation.ADD_VALUE));
    }
}
