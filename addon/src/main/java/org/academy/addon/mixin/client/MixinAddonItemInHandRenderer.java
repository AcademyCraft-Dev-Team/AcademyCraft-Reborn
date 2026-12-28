package org.academy.addon.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.academy.addon.client.mentalout.ControlledItemInHandRendererBridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandRenderer.class)
public abstract class MixinAddonItemInHandRenderer {
    @Shadow
    protected abstract void renderArmWithItem(AbstractClientPlayer player, float partialTick, float pitch,
                                              InteractionHand hand, float swing, ItemStack stack, float equip,
                                              PoseStack pose, MultiBufferSource buffers, int light);

    @Inject(method = "renderHandsWithItems", at = @At("HEAD"), cancellable = true)
    private void academy$controlledHands(float partialTick, PoseStack pose, MultiBufferSource.BufferSource buffers,
                                          LocalPlayer ignoredLocalPlayer, int ignoredLight, CallbackInfo ci) {
        if (ControlledItemInHandRendererBridge.render(this::renderArmWithItem, partialTick, pose, buffers)) ci.cancel();
    }
}
