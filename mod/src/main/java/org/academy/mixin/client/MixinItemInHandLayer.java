package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.academy.api.client.render.vfxgraph.shape.ThirdPersonItemSurface;
import org.academy.internal.client.animation.EntityRenderContext;
import org.academy.internal.client.renderer.special.AbilityControlTabletSpecialRenderer;
import org.academy.internal.client.renderer.special.ImagPhaseDowsingRodSpecialRenderer;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ItemInHandLayer.class)
public abstract class MixinItemInHandLayer {
    @Unique
    private static final String academy$render = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/world/entity/LivingEntity;FFFFFF)V";

    @ModifyExpressionValue(method = academy$render, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;getMainHandItem()Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack academy$hideMagneticWeapon(ItemStack stack, @Local(argsOnly = true) LivingEntity entity) {
        if (!(entity instanceof AbstractClientPlayer)) return stack;
        var data = entity.getExistingDataOrNull(AttachmentTypes.MAGNETIC_WEAPON_DATA.get());
        return data != null && data.active() && data.hideMainHand() ? ItemStack.EMPTY : stack;
    }

    @WrapMethod(method = academy$render)
    private void academy$renderThirdPersonItems(PoseStack pose, MultiBufferSource buffers, int light, LivingEntity entity,
                                                float walk, float speed, float partialTick, float age, float yaw, float pitch,
                                                Operation<Void> original) {
        AbilityControlTabletSpecialRenderer.prepareThirdPersonRender(entity);
        ImagPhaseDowsingRodSpecialRenderer.prepareThirdPersonRender(entity);
        if (!(entity instanceof AbstractClientPlayer player) || EntityRenderContext.isInventoryPreview(player)) {
            original.call(pose, buffers, light, entity, walk, speed, partialTick, age, yaw, pitch);
            return;
        }
        var state = EntityRenderContext.current(player);
        if (state != null) {
            ThirdPersonItemSurface.beginOwner(player.getId(), state.x, state.y, state.z);
        } else {
            var position = player.getPosition(partialTick);
            ThirdPersonItemSurface.beginOwner(player.getId(), position.x, position.y, position.z);
        }
        try {
            original.call(pose, buffers, light, entity, walk, speed, partialTick, age, yaw, pitch);
        } finally {
            ThirdPersonItemSurface.endOwner();
        }
    }
}
