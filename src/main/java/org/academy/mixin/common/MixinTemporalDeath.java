package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.server.time.TemporalLifecycleHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Collection;

@Mixin(LivingEntity.class)
abstract class MixinTemporalDeath {
    // Only the accepted vanilla death path. A cancellable event, unload or discard is not proof of death.
    @WrapOperation(method = "die", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;dropAllDeathLoot(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;)V"))
    private void academy$recordDeath(LivingEntity actor, ServerLevel level, DamageSource source, Operation<Void> original) {
        TemporalLifecycleHooks.death(actor, level, source, original);
    }

    @WrapOperation(method = "dropAllDeathLoot", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/common/CommonHooks;onLivingDrops(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/damagesource/DamageSource;Ljava/util/Collection;Z)Z"))
    private boolean academy$recordLoot(LivingEntity actor, DamageSource source, Collection<ItemEntity> drops,
                                       boolean recentlyHit, Operation<Boolean> original) {
        TemporalLifecycleHooks.drops(actor, drops);
        boolean cancelled = original.call(actor, source, drops, recentlyHit);
        TemporalLifecycleHooks.afterDrops(actor, drops, cancelled);
        return cancelled;
    }

    @WrapOperation(method = "dropExperience", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/ExperienceOrb;award(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/phys/Vec3;I)V"))
    private void academy$recordExperience(ServerLevel level, Vec3 position, int amount, Operation<Void> original) {
        TemporalLifecycleHooks.experience(LivingEntity.class.cast(this), level, position, amount, original);
    }
}
