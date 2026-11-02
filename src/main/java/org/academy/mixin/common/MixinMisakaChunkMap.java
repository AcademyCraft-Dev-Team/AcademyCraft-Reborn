package org.academy.mixin.common;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.world.entity.Entity;
import org.academy.internal.common.world.entity.misaka.protection.MisakaGuardedCollections;
import org.academy.internal.common.world.entity.misaka.protection.MisakaLifecycleGuard;
import org.academy.internal.common.world.entity.misaka.protection.MisakaTrackedEntityState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChunkMap.class)
public abstract class MixinMisakaChunkMap {
    @Shadow @Final @Mutable private Int2ObjectMap<Object> entityMap;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void academy$guardMisakaTrackers(CallbackInfo ci) {
        entityMap = MisakaGuardedCollections.ints(entityMap, MisakaGuardedCollections::mayRemoveTracker);
    }

    @Inject(method = "removeEntity", at = @At("HEAD"), cancellable = true)
    private void academy$guardMisakaTrackerRemoval(Entity entity, CallbackInfo ci) {
        if (!MisakaLifecycleGuard.allowIndexMutation(entity, MisakaLifecycleGuard.IndexOperation.TRACKING)) ci.cancel();
    }
}
