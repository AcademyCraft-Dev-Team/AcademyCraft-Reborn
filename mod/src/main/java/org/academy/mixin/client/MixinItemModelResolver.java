package org.academy.mixin.client;

import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.academy.internal.client.renderer.special.AbilityControlTabletSpecialRenderer;
import org.academy.internal.client.renderer.special.ImagPhaseDowsingRodSpecialRenderer;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemModelResolver.class)
public abstract class MixinItemModelResolver {
    @Inject(method = "updateForTopItem", at = @At("HEAD"))
    private void academy$prepareHeldItem(ItemStackRenderState ignoredOutput, ItemStack stack, ItemDisplayContext displayContext,
                                         @Nullable Level level, @Nullable ItemOwner owner, int ignoredSeed, CallbackInfo ignoredCi) {
        if (!displayContext.firstPerson() || !(owner instanceof LivingEntity entity)) return;
        AbilityControlTabletSpecialRenderer.prepareItemRender(entity, stack, displayContext);
        ImagPhaseDowsingRodSpecialRenderer.prepareItemRender(entity, stack, displayContext);
    }
}
