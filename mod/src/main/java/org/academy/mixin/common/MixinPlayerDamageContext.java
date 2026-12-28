package org.academy.mixin.common;

import net.neoforged.neoforge.common.damagesource.DamageContainer;
import org.spongepowered.asm.mixin.injection.At;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Player;
import org.academy.api.server.damage.HealthDamageObservations;
import org.academy.internal.common.ability.level0.skills.OutputControl;
import org.academy.internal.common.attribute.PlayerAttributeRuntime;
import org.academy.internal.common.world.damagesource.CategoryDamageRuntime;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(Player.class)
public abstract class MixinPlayerDamageContext {
    @WrapMethod(method = "actuallyHurt")
    private void academy$damageContext(DamageSource source, float amount, Operation<Void> original) {
        if (CategoryDamageRuntime.blocksOutgoingDamage(source)) return;
        PlayerAttributeRuntime.pushDamageContext(source);
        OutputControl.pushDamageContext(source);
        try {
            HealthDamageObservations.observe(
                    Player.class.cast(this), source, amount, () -> original.call(source, amount));
        } finally {
            OutputControl.popDamageContext();
            PlayerAttributeRuntime.popDamageContext();
        }
    }

    @WrapOperation(method = "actuallyHurt", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/player/Player;onDamageTaken(Lnet/neoforged/neoforge/common/damagesource/DamageContainer;)V"))
    private void academy$deferPlayerDamageReceipt(Player player, DamageContainer completion, Operation<Void> original) {
        HealthDamageObservations.recordDamageLifecycle(player, completion.getSource());
        HealthDamageObservations.commitIntendedDamage(player, completion.getSource());
        if (!HealthDamageObservations.deferDamageCompletion(player, completion, true)) {
            original.call(player, completion);
        }
    }
}
