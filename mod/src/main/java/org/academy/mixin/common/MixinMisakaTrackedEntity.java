package org.academy.mixin.common;

import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.network.ServerPlayerConnection;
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

import java.util.Set;

@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
public abstract class MixinMisakaTrackedEntity implements MisakaTrackedEntityState {
    @Shadow
    @Final
    private Entity entity;
    @Shadow
    @Final
    private ServerEntity serverEntity;
    @Shadow
    @Final
    @Mutable
    private Set<ServerPlayerConnection> seenBy;

    @Shadow
    private int getEffectiveRange() {
        throw new AssertionError();
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void academy$guardMisakaPairingSet(CallbackInfo ignoredCi) {
        seenBy = MisakaGuardedCollections.set(seenBy,
                MisakaLifecycleGuard.pairingChanges(entity, serverEntity, false),
                MisakaLifecycleGuard.pairingChanges(entity, serverEntity, true));
    }

    @Override
    public Entity academy$trackedEntity() {
        return entity;
    }

    @Override
    public ServerEntity academy$serverEntity() {
        return serverEntity;
    }

    @Override
    public Set<ServerPlayerConnection> academy$seenBy() {
        return seenBy;
    }

    @Override
    public int academy$effectiveRange() {
        return getEffectiveRange();
    }
}
