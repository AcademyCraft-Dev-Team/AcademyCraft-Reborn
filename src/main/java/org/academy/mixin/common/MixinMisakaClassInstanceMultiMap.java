package org.academy.mixin.common;

import net.minecraft.util.ClassInstanceMultiMap;
import net.minecraft.world.level.entity.EntityAccess;
import org.academy.internal.common.world.entity.misaka.protection.MisakaGuardedCollections;
import org.academy.internal.common.world.entity.misaka.protection.MisakaLifecycleGuard;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

@Mixin(ClassInstanceMultiMap.class)
public abstract class MixinMisakaClassInstanceMultiMap<T> {
    @Shadow @Final private Class<T> baseClass;
    @Shadow @Final @Mutable private Map<Class<?>, List<T>> byClass;
    @Shadow @Final @Mutable private List<T> allInstances;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void academy$guardMisakaSectionLists(Class<T> baseClass, CallbackInfo ci) {
        if (!EntityAccess.class.isAssignableFrom(baseClass)) return;
        allInstances = MisakaGuardedCollections.list(allInstances,
                MisakaGuardedCollections.membership(MisakaLifecycleGuard.IndexOperation.SECTION));
        byClass.put(baseClass, allInstances);
        byClass = MisakaGuardedCollections.map(byClass, MisakaGuardedCollections::mayRemoveContents);
    }

    @Redirect(method = "find", at = @At(value = "INVOKE", target = "Ljava/util/Map;computeIfAbsent(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;"))
    private Object academy$guardMisakaCachedList(Map<Class<?>, List<T>> map, Object key, Function<Class<?>, List<T>> factory) {
        return map.computeIfAbsent((Class<?>) key, type -> {
            var list = factory.apply(type);
            return EntityAccess.class.isAssignableFrom(baseClass)
                    ? MisakaGuardedCollections.list(list, MisakaGuardedCollections.membership(
                    MisakaLifecycleGuard.IndexOperation.SECTION)) : list;
        });
    }
}
