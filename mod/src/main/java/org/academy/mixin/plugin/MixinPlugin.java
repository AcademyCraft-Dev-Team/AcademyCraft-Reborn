package org.academy.mixin.plugin;

import net.neoforged.fml.loading.FMLLoader;
import org.academy.api.client.compatibility.IrisIntegration;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.mixin.transformer.meta.MixinMerged;
import org.spongepowered.asm.util.Annotations;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class MixinPlugin implements IMixinConfigPlugin {
    @Override
    public void onLoad(String mixinPackage) {
        IrisIntegration.init();
    }

    @Override
    public @Nullable String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.startsWith("org.academy.mixin.client.MixinSodium")) {
            return FMLLoader.getLoadingModList().getMods().stream().anyMatch(mod ->
                    mod.getModId().equals("sodium") && mod.getVersion().toString().split("\\+", 2)[0].equals("0.8.15"));
        }
        if (mixinClassName.startsWith("org.academy.mixin.client.MixinYsm")) {
            return FMLLoader.getLoadingModList().getMods().stream().anyMatch(mod ->
                    mod.getModId().equals("yes_steve_model")
                            && mod.getVersion().toString().equals("2.6.5-neoforge+mc1.21.1"));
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
        switch (mixinClassName) {
            case "org.academy.mixin.client.MixinPlayerModel" -> guardViltrumitePoseReset(targetClass);
            case "org.academy.mixin.common.MixinTemporalServerBoundary",
                 "org.academy.mixin.client.MixinTemporalClientBoundary",
                 "org.academy.mixin.client.MixinTemporalInputBoundary" -> bindTemporalCallbacks(targetClass);
        }
    }

    static void guardViltrumitePoseReset(ClassNode model) {
        for (var method : model.methods) {
            if (!method.name.endsWith("$onSetAngles") || (method.access & Opcodes.ACC_STATIC) != 0
                    || !method.desc.equals("(Lnet/minecraft/world/entity/LivingEntity;FFFFFLorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V")) continue;
            var merged = Annotations.getVisible(method, MixinMerged.class);
            if (merged == null || !"dev.baranhan.viltrumiteflight.client.mixin.PlayerModelMixin"
                    .equals(Annotations.getValue(merged, "mixin", ""))) continue;
            for (var instruction : method.instructions) {
                if (!(instruction instanceof MethodInsnNode call) || !call.name.equals("isCrouching")
                        || !call.owner.equals("net/minecraft/world/entity/LivingEntity") || !call.desc.equals("()Z")
                        || !(call.getNext() instanceof VarInsnNode store) || store.getOpcode() != Opcodes.ISTORE) continue;
                var guard = new InsnList();
                guard.add(new VarInsnNode(Opcodes.ALOAD, 0));
                guard.add(new VarInsnNode(Opcodes.ALOAD, 1));
                guard.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, model.superName, "academy$protectPlayerPose",
                        "(Lnet/minecraft/world/entity/LivingEntity;)Z", false));
                guard.add(new InsnNode(Opcodes.IOR));
                method.instructions.insert(call, guard);
                method.maxStack = Math.max(method.maxStack, 3);
                return;
            }
        }
    }

    static void bindTemporalCallbacks(ClassNode target) {
        var foreign = new HashSet<String>();
        for (var method : target.methods) {
            var merged = Annotations.getVisible(method, MixinMerged.class);
            if (merged == null || !method.desc.endsWith("Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V")) continue;
            String mixin = Annotations.getValue(merged, "mixin", "");
            if (!mixin.startsWith("org.academy.mixin.")) foreign.add(method.name + method.desc);
        }
        if (foreign.isEmpty()) return;
        for (var method : target.methods) {
            int wrapper = method.name.indexOf("$mixinextras$wrapped");
            int entity = switch (wrapper < 0 ? method.name : method.name.substring(0, wrapper)) {
                case "tickNonPassenger" -> 1;
                case "tickPassenger" -> 2;
                case "keyPress", "onPress", "onScroll", "turnPlayer",
                     "handleKey", "handleMouseButton", "handleMouseScroll" -> 0;
                default -> -1;
            };
            if (entity == -1) continue;
            var name = entity == 0 ? "academy$temporalInputFallback" : "academy$temporalTickFallback";
            var handler = target.methods.stream().filter(candidate -> candidate.name.equals(name)).findFirst();
            if (handler.isEmpty()) continue;
            for (var instruction : method.instructions.toArray()) {
                if (!(instruction instanceof MethodInsnNode call) || !call.owner.equals(target.name)
                        || !foreign.contains(call.name + call.desc)) continue;
                if (call.getPrevious() instanceof MethodInsnNode previous && previous.name.equals(name)) continue;
                if (entity != 0) {
                    method.instructions.insertBefore(call, new VarInsnNode(Opcodes.ALOAD, entity));
                    method.maxStack++;
                }
                method.instructions.insertBefore(call, new MethodInsnNode(Opcodes.INVOKESTATIC, target.name,
                        name, handler.get().desc, false));
            }
        }
    }
}
