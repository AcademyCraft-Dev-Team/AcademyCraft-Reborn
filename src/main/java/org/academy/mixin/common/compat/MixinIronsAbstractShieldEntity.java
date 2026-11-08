package org.academy.mixin.common.compat;

import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.Entity;
import org.academy.api.server.entity.ShieldSuppressionService;
import org.academy.internal.common.compat.IronsShieldAccess;
import org.academy.internal.common.compat.IronsShieldPoolAdapter;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Audited against irons_spellbooks 26.2.0-3.16.2: this is entity shield HP, not living health. */
@Pseudo
@Mixin(targets = "io.redspace.ironsspellbooks.entity.spells.AbstractShieldEntity", remap = false)
public abstract class MixinIronsAbstractShieldEntity implements IronsShieldAccess {
    @Shadow @Final private static EntityDataAccessor<Float> DATA_HEALTH_ID;
    @Shadow public abstract void setHealth(float health);
    @Unique private float academy$shieldCeiling = Float.POSITIVE_INFINITY;

    @Override public float academy$rawShieldHealth() {
        return ((Entity) (Object) this).getEntityData().get(DATA_HEALTH_ID);
    }

    @Override public void academy$writeShieldHealth(float amount) {
        setHealth(amount);
    }

    @Override public void academy$shieldHealthCeiling(float ceiling) {
        academy$shieldCeiling = Float.isFinite(ceiling) ? Math.max(0.0f, ceiling) : Float.POSITIVE_INFINITY;
    }

    @Inject(method = "getHealth()F", at = @At("RETURN"), cancellable = true)
    private void academy$limitShieldHealthRead(CallbackInfoReturnable<Float> callback) {
        var subject = (Entity) (Object) this;
        if (subject.level().isClientSide() || !Float.isFinite(academy$shieldCeiling)
                || ShieldSuppressionService.isRawRead(subject)) return;
        callback.setReturnValue(academy$clampShieldHealth(callback.getReturnValueF()));
    }

    @ModifyVariable(method = "setHealth(F)V", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private float academy$limitShieldHealthSetter(float requested) {
        if (((Entity) (Object) this).level().isClientSide()) return requested;
        return academy$clampShieldHealth(requested);
    }

    @Inject(method = "setHealth(F)V", at = @At("RETURN"))
    private void academy$commitShieldHealth(float amount, CallbackInfo callback) {
        var subject = (Entity) (Object) this;
        if (!subject.level().isClientSide()) {
            ShieldSuppressionService.recordCommitted(subject, IronsShieldPoolAdapter.POOL, academy$rawShieldHealth());
        }
    }

    @Unique private float academy$clampShieldHealth(float requested) {
        if (!Float.isFinite(academy$shieldCeiling)) return requested;
        return Float.isFinite(requested) ? Math.clamp(requested, 0.0f, academy$shieldCeiling) : academy$shieldCeiling;
    }
}
