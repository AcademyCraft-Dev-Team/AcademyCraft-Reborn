package org.academy.mixin.common;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import org.academy.internal.common.world.entity.misaka.protection.MisakaLifecycleGuard;
import org.academy.internal.common.world.entity.misaka.protection.MisakaSectionCallbackState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.world.level.entity.PersistentEntitySectionManager$Callback")
public abstract class MixinMisakaPersistentEntityCallback implements MisakaSectionCallbackState {
    @Shadow
    @Final
    private EntityAccess entity;
    @Shadow
    private long currentSectionKey;
    @Shadow
    private EntitySection<?> currentSection;

    @Override
    public long academy$currentSectionKey() {
        return currentSectionKey;
    }

    @Override
    public EntitySection<?> academy$currentSection() {
        return currentSection;
    }

    @Inject(method = "onRemove", at = @At("HEAD"), cancellable = true)
    private void academy$guardMisakaCallbackRemoval(Entity.RemovalReason ignoredReason, CallbackInfo ci) {
        if (!MisakaLifecycleGuard.allowIndexMutation(entity, MisakaLifecycleGuard.IndexOperation.SECTION)) ci.cancel();
    }
}
