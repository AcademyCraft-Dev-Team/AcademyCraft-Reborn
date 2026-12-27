package org.academy.addon.client.mentalout;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.ClientHooks;

public final class ControlledItemInHandRendererBridge {
    private ControlledItemInHandRendererBridge() {
    }

    @FunctionalInterface
    public interface ArmRenderer {
        void render(AbstractClientPlayer player, float partialTick, float pitch, InteractionHand hand, float swing,
                    ItemStack stack, float equip, PoseStack pose, MultiBufferSource buffers, int light);
    }

    public static boolean render(ArmRenderer renderer, float partialTick, PoseStack pose,
                                 MultiBufferSource.BufferSource buffers) {
        var view = PlayerControlClientState.targetViewState();
        if (view == null || !(PlayerControlClientState.controlledViewEntity() instanceof AbstractClientPlayer player)) return false;
        var client = Minecraft.getInstance();
        if (!client.options.getCameraType().isFirstPerson()) return false;
        var light = client.getEntityRenderDispatcher().getPackedLightCoords(player, partialTick);
        var pitch = PlayerControlClientState.controllerViewPitch();
        for (var hand : InteractionHand.values()) {
            var stack = hand == InteractionHand.MAIN_HAND ? view.selectedItem() : view.offhand();
            var swing = player.swingingArm == hand ? player.getAttackAnim(partialTick) : 0;
            if (!ClientHooks.renderSpecificFirstPersonHand(hand, pose, buffers, light, partialTick, pitch, swing, 0, stack)) {
                renderer.render(player, partialTick, pitch, hand, swing, stack, 0, pose, buffers, light);
            }
        }
        buffers.endBatch();
        return true;
    }
}
