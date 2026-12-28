package org.academy.mixin.common;

import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerEquipment;
import net.minecraft.world.item.ItemStack;
import org.academy.internal.server.time.TemporalEquipmentSync;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

@Mixin(LivingEntity.class)
public abstract class MixinTemporalEquipmentSync implements TemporalEquipmentSync {
    @Shadow @Final protected EntityEquipment equipment;
    @Unique private boolean academy$equipmentReplayed;

    @Override public boolean academy$hasStandardEquipment() {
        return equipment.getClass() == ((Object) this instanceof Player ? PlayerEquipment.class : EntityEquipment.class);
    }

    @Override public void academy$markEquipmentReplayed() { academy$equipmentReplayed = true; }

    // A replay sent absolute slots while simulation was frozen. The ordinary swap event would swap them back.
    @Inject(method = "handleHandSwap", at = @At("HEAD"), cancellable = true)
    private void academy$preferAbsoluteEquipment(Map<EquipmentSlot, ItemStack> ignoredChanges, CallbackInfo ci) {
        if (academy$equipmentReplayed) ci.cancel();
    }

    @Inject(method = "detectEquipmentUpdates", at = @At("RETURN"))
    private void academy$finishReconciliation(CallbackInfo ignoredCi) {
        academy$equipmentReplayed = false;
    }
}
