package org.academy.mixin.common;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityTickList;
import org.academy.internal.common.world.entity.misaka.protection.MisakaGuardedCollections;
import org.academy.internal.common.world.entity.misaka.protection.MisakaLifecycleGuard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityTickList.class)
public abstract class MixinMisakaEntityTickList {
    @Shadow private Int2ObjectMap<Entity> active;
    @Shadow private Int2ObjectMap<Entity> passive;
    @Shadow private Int2ObjectMap<Entity> iterated;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void academy$guardMisakaTickStorage(CallbackInfo ignoredCi) {
        active = MisakaGuardedCollections.ints(active, MisakaGuardedCollections.membership(MisakaLifecycleGuard.IndexOperation.TICK));
        passive = MisakaGuardedCollections.ints(passive, MisakaGuardedCollections.membership(MisakaLifecycleGuard.IndexOperation.TICK));
    }

    @Inject(method = "ensureActiveIsNotIterated", at = @At("HEAD"), cancellable = true)
    private void academy$copyProtectedTickStorage(CallbackInfo ci) {
        // Keep iteration on its original snapshot. Lithium's concrete-map clone cannot
        // clone our guarded view, so copy through the map interface and protect the copy.
        if (active == iterated) {
            passive = active;
            active = MisakaGuardedCollections.ints(new Int2ObjectLinkedOpenHashMap<>(active),
                    MisakaGuardedCollections.membership(MisakaLifecycleGuard.IndexOperation.TICK));
        }
        ci.cancel();
    }

    @Inject(method = "remove", at = @At("HEAD"), cancellable = true)
    private void academy$guardMisakaTickRemoval(Entity entity, CallbackInfo ci) {
        if (!MisakaLifecycleGuard.allowIndexMutation(entity, MisakaLifecycleGuard.IndexOperation.TICK)) ci.cancel();
    }
}
