package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.academy.internal.common.ability.accelerator.space.VectorSpaceRuntime;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(LivingEntity.class)
public abstract class MixinVectorSpaceRandomTeleport {
    @WrapMethod(method = "randomTeleport(DDDZLnet/minecraft/world/item/ItemStack;)Z")
    private boolean academy$observeRandomTeleport(double x, double y, double z, boolean particles, ItemStack item,
                                                  Operation<Boolean> original) {
        var subject = LivingEntity.class.cast(this);
        var level = subject.level();
        var from = subject.position();
        boolean success = original.call(x, y, z, particles, item);
        if (success && item.is(Items.CHORUS_FRUIT)) {
            VectorSpaceRuntime.completed(subject, level, from, "chorus", null);
        } else if (success && item.isEmpty() && subject instanceof EnderMan) {
            VectorSpaceRuntime.completed(subject, level, from, "enderman", null);
        }
        return success;
    }
}
