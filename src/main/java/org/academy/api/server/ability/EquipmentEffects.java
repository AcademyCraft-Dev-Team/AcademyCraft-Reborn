package org.academy.api.server.ability;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import org.academy.api.common.attribute.PlayerAttributes;
import org.academy.internal.common.attribute.PlayerAttributeRuntime;
import org.jspecify.annotations.Nullable;

import java.util.Map;

/** Source-owned temporary equipment effects. Zero removes only the specified source. */
public final class EquipmentEffects {
    private EquipmentEffects() {
    }

    public static void setCpCapacity(ServerPlayer player, Identifier source, float bonus) {
        player.level().getServer().getAcademyCraftServer().getAbilitySystemServer()
                .setPlayerEquipmentMaxCpBonus(player.getUUID(), source, bonus);
    }

    public static void setCpCapacities(ServerPlayer player, Map<Identifier, Float> bonuses) {
        player.level().getServer().getAcademyCraftServer().getAbilitySystemServer()
                .setPlayerEquipmentMaxCpBonuses(player.getUUID(), bonuses);
    }

    /** Works for any living subject that supplies the public P.R.O.P.S attributes. */
    public static void setPhysicalBoost(LivingEntity subject, Identifier source, double muscle, double dexterity) {
        setModifier(subject.getAttribute(PlayerAttributes.MUSCLE_STRENGTH), source, muscle);
        setModifier(subject.getAttribute(PlayerAttributes.DEXTERITY), source, dexterity);
        PlayerAttributeRuntime.syncLiving(subject);
    }

    private static void setModifier(@Nullable AttributeInstance attribute, Identifier source, double amount) {
        if (attribute == null) return;
        double safe = Double.isFinite(amount) ? Math.max(0, amount) : 0;
        var previous = attribute.getModifier(source);
        if (previous != null && Double.compare(previous.amount(), safe) == 0) return;
        attribute.removeModifier(source);
        if (safe > 0) attribute.addTransientModifier(new AttributeModifier(source, safe, AttributeModifier.Operation.ADD_VALUE));
    }
}
