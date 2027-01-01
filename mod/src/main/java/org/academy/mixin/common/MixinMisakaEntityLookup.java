package org.academy.mixin.common;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntityLookup;
import org.academy.internal.common.world.entity.misaka.protection.MisakaGuardedCollections;
import org.academy.internal.common.world.entity.misaka.protection.MisakaLifecycleGuard;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.UUID;

@Mixin(EntityLookup.class)
public abstract class MixinMisakaEntityLookup<T extends EntityAccess> {
    @Shadow
    @Final
    @Mutable
    private Int2ObjectMap<T> byId;
    @Shadow
    @Final
    @Mutable
    private Map<UUID, T> byUuid;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void academy$guardMisakaLookupStorage(CallbackInfo ignoredCi) {
        byId = MisakaGuardedCollections.ints(byId, MisakaGuardedCollections.membership(MisakaLifecycleGuard.IndexOperation.LOOKUP));
        byUuid = MisakaGuardedCollections.map(byUuid, MisakaGuardedCollections.membership(MisakaLifecycleGuard.IndexOperation.LOOKUP));
    }

    @Inject(method = "remove", at = @At("HEAD"), cancellable = true)
    private void academy$guardMisakaLookupRemoval(T entity, CallbackInfo ci) {
        if (!MisakaLifecycleGuard.allowIndexMutation(entity, MisakaLifecycleGuard.IndexOperation.LOOKUP)) ci.cancel();
    }
}
