package org.academy.mixin.common;

import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.academy.internal.server.time.TemporalEquipmentSync;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

@Mixin(LivingEntity.class)
public abstract class MixinTemporalEquipmentSync implements TemporalEquipmentSync {
    @Unique private boolean academy$equipmentReplayed;

    @Override public boolean academy$hasStandardEquipment() {
        var entity = LivingEntity.class.cast(this);
        return entity instanceof Player || entity instanceof Mob || entity instanceof ArmorStand;
    }

    @Override public void academy$markEquipmentReplayed() { academy$equipmentReplayed = true; }

    @Inject(method = "handleHandSwap", at = @At("HEAD"), cancellable = true)
    private void academy$preferAbsoluteEquipment(Map<EquipmentSlot, ItemStack> ignoredChanges, CallbackInfo ci) {
        if (academy$equipmentReplayed) ci.cancel();
    }

    @Inject(method = "detectEquipmentUpdates", at = @At("RETURN"))
    private void academy$finishReconciliation(CallbackInfo ignoredCi) {
        academy$equipmentReplayed = false;
    }
}
