package org.academy.hack.coremod.transform;

import org.jspecify.annotations.Nullable;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;
import org.spongepowered.asm.mixin.transformer.ext.Extensions;
import org.spongepowered.asm.mixin.transformer.ext.IExtension;
import org.spongepowered.asm.mixin.transformer.ext.ITargetClassContext;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class AcademyMixinPlugin implements IMixinConfigPlugin, IExtension {
    private final VectorMixinIntegrity integrity = new VectorMixinIntegrity();

    @Override
    public void onLoad(String mixinPackage) {
        if (AcademyCoremodProvider.TRANSFORMER.isEmpty()) return;
        var transformer = (IMixinTransformer) MixinEnvironment.getCurrentEnvironment().getActiveTransformer();
        ((Extensions) transformer.getExtensions()).add(this);
    }

    @Override
    public void acceptTargets(Set<String> own, Set<String> others) {
        var targets = new HashSet<>(others);
        targets.addAll(own);
        AcademyCoremodProvider.TRANSFORMER.ifPresent(transformer -> transformer.deferToMixin(targets));
    }

    @Override
    public boolean checkActive(MixinEnvironment environment) {
        return true;
    }

    @Override
    public void preApply(ITargetClassContext context) {
        integrity.capture(context.getClassNode());
    }

    @Override
    public void postApply(ITargetClassContext context) {
        var node = context.getClassNode();
        integrity.restore(node);
        AcademyCoremodProvider.TRANSFORMER.ifPresent(transformer -> transformer.apply(node));
    }

    @Override public void export(MixinEnvironment env, String name, boolean force, ClassNode node) {}
    @Override public @Nullable String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String target, String mixin) { return true; }
    @Override public List<String> getMixins() { return List.of(); }
    @Override public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
    @Override public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
}
