package org.academy.internal.server.time;

import net.minecraft.network.protocol.game.ClientboundSetHealthPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.server.damage.HealthLossGuards;
import org.academy.api.server.entity.EntityExecutionService;
import org.academy.internal.common.entitycontrol.HealthOffsetAccess;
import org.academy.internal.server.entity.EntityDeathRuntime;
import org.jspecify.annotations.Nullable;

record TemporalLivingFrame(float health, float absorption, int air, int fire, int frozen, int hurtTime,
                           int hurtDuration, @Nullable TemporalStatusFrame effects,
                           @Nullable TemporalEquipmentFrame equipment) {
    static TemporalLivingFrame capture(LivingEntity entity, @Nullable TemporalLivingFrame previous) {
        var effects = TemporalStatusFrame.capture(entity, previous == null ? null : previous.effects);
        var equipment = TemporalEquipmentFrame.capture(entity, previous == null ? null : previous.equipment);
        if (previous != null && previous.effects == effects && previous.equipment == equipment
                && previous.health == entity.getHealth() && previous.absorption == entity.getAbsorptionAmount()
                && previous.air == entity.getAirSupply() && previous.fire == entity.getRemainingFireTicks()
                && previous.frozen == entity.getTicksFrozen() && previous.hurtTime == entity.hurtTime
                && previous.hurtDuration == entity.hurtDuration) return previous;
        return new TemporalLivingFrame(entity.getHealth(), entity.getAbsorptionAmount(), entity.getAirSupply(),
                entity.getRemainingFireTicks(), entity.getTicksFrozen(), entity.hurtTime, entity.hurtDuration,
                effects, equipment);
    }

    boolean restore(LivingEntity entity) {
        if (!entity.isAlive() || EntityExecutionService.isTerminal(entity) || EntityDeathRuntime.isLethal(entity)
                || EntityExecutionService.isDeathCommit(entity) || !Float.isFinite(health) || health <= 0) return false;
        boolean restoredEffects = effects != null && effects.restore(entity);
        boolean restoredEquipment = equipment != null && equipment.restore(entity);
        entity.setAirSupply(air);
        entity.setRemainingFireTicks(fire);
        entity.setSharedFlagOnFire(fire > 0);
        entity.setTicksFrozen(frozen);
        entity.hurtTime = hurtTime;
        entity.hurtDuration = hurtDuration;
        if (Float.isFinite(absorption) && entity.getAbsorptionAmount() != absorption) {
            entity.setAbsorptionAmount(absorption);
        }
        return restoreHealth(entity) && entity.getAbsorptionAmount() == absorption && restoredEffects && restoredEquipment;
    }

    private boolean restoreHealth(LivingEntity entity) {
        float before = entity.getHealth();
        if (before == health) return true;
        // Never bill an active resource-backed defense for a historical decrease or undo a true-health projection.
        if (((HealthOffsetAccess) entity).academy$getHealthOffset() != null || !(entity.getMaxHealth() > 0)
                || health < before && HealthLossGuards.hasProtection(entity)) return false;
        entity.setHealth(health);
        if (entity instanceof ServerPlayer player && player.connection != null && player.getHealth() != before) {
            var food = player.getFoodData();
            player.connection.send(new ClientboundSetHealthPacket(player.getHealth(), food.getFoodLevel(),
                    food.getSaturationLevel()));
        }
        return entity.getHealth() == health;
    }
}
