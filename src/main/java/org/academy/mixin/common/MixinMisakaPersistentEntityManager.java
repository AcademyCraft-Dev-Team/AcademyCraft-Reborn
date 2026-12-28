package org.academy.mixin.common;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntityLookup;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.level.entity.Visibility;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.common.world.entity.misaka.protection.MisakaGuardedCollections;
import org.academy.internal.common.world.entity.misaka.protection.MisakaPersistentEntityManagerAccess;
import org.academy.internal.common.world.entity.misaka.protection.MisakaLifecycleGuard;
import org.academy.internal.common.world.entity.misaka.protection.MisakaSectionCallbackState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;
import java.util.UUID;

@Mixin(PersistentEntitySectionManager.class)
public abstract class MixinMisakaPersistentEntityManager<T extends EntityAccess> implements MisakaPersistentEntityManagerAccess {
    @Shadow @Final @Mutable private Set<UUID> knownUuids;
    @Shadow @Final private Long2ObjectMap<Visibility> chunkVisibility;
    @Shadow @Final private EntityLookup<T> visibleEntityStorage;
    @Shadow @Final private EntitySectionStorage<T> sectionStorage;
    @Shadow private boolean addEntityWithoutEvent(T entity, boolean loaded) { throw new AssertionError(); }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void academy$guardMisakaKnownUuids(CallbackInfo ignoredCi) {
        knownUuids = MisakaGuardedCollections.set(knownUuids, MisakaLifecycleGuard::allowUuidRemoval);
    }

    @Inject(method = "addEntityWithoutEvent", at = @At("HEAD"), cancellable = true)
    private void academy$requireMisakaIdentityBeforeAdmission(T entity, boolean ignoredLoaded, CallbackInfoReturnable<Boolean> cir) {
        if (!MisakaLifecycleGuard.allowAdmission(this, entity)) cir.setReturnValue(false);
    }

    @Override public Set<UUID> academy$getKnownUuids() { return knownUuids; }
    @Override public Long2ObjectMap<Visibility> academy$getChunkVisibility() { return chunkVisibility; }

    @Override @SuppressWarnings("unchecked")
    public void academy$repairMisaka(MisakaSisterEntity sister) {
        if (!MisakaLifecycleGuard.isRepairing(sister)) return;
        long key = SectionPos.asLong(sister.blockPosition());
        var section = sectionStorage.getOrCreateSection(key);
        var callback = ((MisakaEntityLifecycleAccess) sister).academy$getLifecycleCallback();
        boolean inSection = section.getEntities().anyMatch(entity -> entity == sister);
        boolean callbackValid = callback instanceof MisakaSectionCallbackState state
                && state.academy$currentSectionKey() == key && state.academy$currentSection() == section;
        if (!knownUuids.contains(sister.getUUID()) || !inSection || !callbackValid) {
            // Admission invokes tracking-start callbacks. Remove the old tracker first so a
            // partial index repair cannot leave duplicate network trackers or throw on re-add.
            if (sister.level() instanceof ServerLevel level
                    && ((MisakaChunkMapAccess) level.getChunkSource().chunkMap).academy$getTrackedEntities().containsKey(sister.getId())) {
                level.getChunkSource().removeEntity(sister);
            }
            if (callback instanceof MisakaSectionCallbackState previous) {
                ((EntitySection<EntityAccess>) previous.academy$currentSection()).remove(sister);
            }
            if (inSection) section.remove((T) sister);
            knownUuids.remove(sister.getUUID());
            visibleEntityStorage.remove((T) sister);
            addEntityWithoutEvent((T) sister, true);
        } else if (section.getStatus().isAccessible()
                && (visibleEntityStorage.getEntity(sister.getUUID()) != sister
                || visibleEntityStorage.getEntity(sister.getId()) != sister)) {
            visibleEntityStorage.remove((T) sister);
            visibleEntityStorage.add((T) sister);
        }
    }
}
