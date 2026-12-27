package org.academy.addon.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import org.academy.addon.registry.AddonAttachmentTypes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelRenderer.class)
public abstract class MixinSixWingVisibility {
    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;isSectionCompiled(Lnet/minecraft/core/BlockPos;)Z"))
    private boolean academy$keepFlyingCameraActor(LevelRenderer renderer, BlockPos pos, Operation<Boolean> original,
                                                  @Local Entity entity) {
        var mc = Minecraft.getInstance();

        if (entity == mc.player && entity == mc.getCameraEntity() && !mc.options.getCameraType().isFirstPerson()
                && mc.player.getAbilities().flying && mc.player.getData(AddonAttachmentTypes.DARKMATTER_SIX_WINGS.get())) return true;
        return original.call(renderer, pos);
    }
}
