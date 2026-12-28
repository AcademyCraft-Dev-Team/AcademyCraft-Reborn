package org.academy.mixin.common;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityEvent;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.server.damage.HealthDamageObservations;
import org.academy.internal.common.ability.accelerator.reflection.compat.VectorDefenseFeedbackTickets;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.server.damage.DefenseFeedbackSuppression;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLevel.class)
public abstract class MixinServerLevelVectorDefenseFeedback {
    @Inject(method = "broadcastDamageEvent", at = @At("TAIL"))
    private void academy$recordCompletedDamageFeedback(Entity entity, DamageSource source, CallbackInfo ignoredCi) {
        if (entity instanceof LivingEntity living) {
            HealthDamageObservations.recordDamageFeedback(living, source);
        }
    }

    @Inject(method = "broadcastDamageEvent", at = @At("HEAD"), cancellable = true)
    private void academy$suppressConfirmedVectorDamage(
            Entity entity,
            DamageSource source,
            CallbackInfo ci
    ) {
        if (entity instanceof LivingEntity living && DefenseFeedbackSuppression.isHurtFeedbackSuppressed(living)
                || entity instanceof ServerPlayer player && (VectorReflection.Server.usesFullInstanceProtection(player)
                || VectorDefenseFeedbackTickets.shouldSuppressDamage(player, source))) {
            ci.cancel();
        }
    }

    @Inject(method = "broadcastEntityEvent", at = @At("HEAD"), cancellable = true)
    private void academy$suppressConfirmedVectorHurtState(Entity entity, byte state, CallbackInfo ci) {
        if (state == EntityEvent.KINETIC_HIT && entity instanceof LivingEntity living
                && DefenseFeedbackSuppression.isHurtFeedbackSuppressed(living)) {
            ci.cancel();
        } else if ((state == EntityEvent.KINETIC_HIT || state == EntityEvent.DEATH)
                && entity instanceof ServerPlayer player
                && (VectorReflection.Server.usesFullInstanceProtection(player)
                || DefenseFeedbackSuppression.isSuppressed(player)
                || VectorDefenseFeedbackTickets.shouldSuppressEntityEvent(player))) {
            ci.cancel();
        }
    }
}
