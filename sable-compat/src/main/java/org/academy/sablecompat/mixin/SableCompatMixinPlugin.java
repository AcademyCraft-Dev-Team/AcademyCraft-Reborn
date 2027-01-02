package org.academy.sablecompat.mixin;

import org.academy.sablecompat.access.SableContainerMixinGate;
import org.academy.sablecompat.access.SableStaffMixinGate;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

public final class SableCompatMixinPlugin implements IMixinConfigPlugin {
    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public @Nullable String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.equals("org.academy.sablecompat.mixins.MixinSablePhysicsStaffHandler")
                || mixinClassName.equals("org.academy.sablecompat.mixins.MixinSablePhysicsStaffDragSession")) {
            return SableStaffMixinGate.state() == SableStaffMixinGate.State.VERIFIED;
        }
        if (mixinClassName.equals("org.academy.sablecompat.mixins.MixinSableSubLevelContainerTick")
                || mixinClassName.equals("org.academy.sablecompat.mixins.MixinSableRestorationIsolation")
                || mixinClassName.equals("org.academy.sablecompat.mixins.MixinSableRestorationPhysics")
                || mixinClassName.equals("org.academy.sablecompat.mixins.MixinSableProvenanceSplit")
                || mixinClassName.equals("org.academy.sablecompat.mixins.MixinSableProvenanceRemoval")
                || mixinClassName.equals("org.academy.sablecompat.mixins.MixinSableStorageClear")
                || mixinClassName.equals("org.academy.sablecompat.mixins.MixinSableJointTracking")) {
            return SableContainerMixinGate.state() == SableContainerMixinGate.State.VERIFIED;
        }
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return List.of();
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
