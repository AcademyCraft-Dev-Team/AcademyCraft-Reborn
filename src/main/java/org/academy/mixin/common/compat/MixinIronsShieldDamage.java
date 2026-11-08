package org.academy.mixin.common.compat;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.entity.ShieldSuppressionService;
import org.academy.internal.common.compat.IronsShieldPoolAdapter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/** ShieldPart routes into takeDamage; observing the root avoids counting all 25 parts. */
@Pseudo
@Mixin(targets = "io.redspace.ironsspellbooks.entity.spells.shield.ShieldEntity", remap = false)
public abstract class MixinIronsShieldDamage {
    @WrapMethod(method = "takeDamage(Lnet/minecraft/world/damagesource/DamageSource;FLnet/minecraft/world/phys/Vec3;)V")
    private void academy$observeShieldDamage(DamageSource source, float amount, Vec3 location,
                                            Operation<Void> original) {
        var subject = (Entity) (Object) this;
        if (subject.level().isClientSide()) {
            original.call(source, amount, location);
            return;
        }
        try (var ignored = ShieldSuppressionService.beginDamage(subject, source, IronsShieldPoolAdapter.POOL, amount)) {
            original.call(source, amount, location);
        }
    }
}
