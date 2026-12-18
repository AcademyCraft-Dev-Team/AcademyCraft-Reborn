package org.academy.mixin.common;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongSortedSet;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.EntitySectionStorage;
import org.academy.internal.common.world.entity.misaka.protection.MisakaGuardedCollections;
import org.academy.internal.common.world.entity.misaka.protection.MisakaLifecycleGuard;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntitySectionStorage.class)
public abstract class MixinMisakaEntitySectionStorage<T extends EntityAccess> {
    @Shadow @Final @Mutable private Long2ObjectMap<EntitySection<T>> sections;
    @Shadow @Final @Mutable private LongSortedSet sectionIds;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void academy$guardMisakaWholeSections(CallbackInfo ci) {
        sections = MisakaGuardedCollections.longs(sections, MisakaGuardedCollections::mayRemoveSection);
        sectionIds = MisakaGuardedCollections.sortedLongs(sectionIds, MisakaGuardedCollections.sectionKeys(sections));
    }

    @Inject(method = "remove", at = @At("HEAD"), cancellable = true)
    private void academy$guardMisakaSectionErase(long key, CallbackInfo ci) {
        var section = sections.get(key);
        if (section != null && !MisakaGuardedCollections.mayRemoveSection(section)) ci.cancel();
    }
}
