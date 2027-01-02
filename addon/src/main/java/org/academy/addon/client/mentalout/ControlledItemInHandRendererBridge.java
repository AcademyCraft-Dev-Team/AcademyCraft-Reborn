package org.academy.addon.client.mentalout;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState.HandRenderSelection;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import org.academy.api.client.ability.ClientAddonHooks;

public final class ControlledItemInHandRendererBridge {
    private ControlledItemInHandRendererBridge() {
    }

    public static void extract(PlayerRenderState state, float partialTick) {
        if (MentalIntrusionClientState.isActive() && !PlayerControlClientState.isController()) {
            state.setRenderData(ClientAddonHooks.HIDE_FIRST_PERSON_HANDS, true);
            return;
        }
        var view = PlayerControlClientState.targetViewState();
        if (view == null || !(PlayerControlClientState.controlledViewEntity() instanceof AbstractClientPlayer player))
            return;
        var client = Minecraft.getInstance();
        if (!client.options.getCameraType().isFirstPerson()) return;
        var renderer = client.getEntityRenderDispatcher().getRenderer(player);
        if (!(renderer.createRenderState(player, partialTick) instanceof AvatarRenderState avatar)) return;
        state.avatarRenderState = avatar;
        var hands = state.firstPersonHandsAndItems;
        hands.mainHandItem = view.selectedItem();
        hands.offHandItem = view.offhand();
        hands.viewXRot = hands.xBob = PlayerControlClientState.controllerViewPitch();
        hands.viewYRot = hands.yBob = PlayerControlClientState.controllerViewYaw();
        hands.isScoping = player.isScoping();
        hands.useItemRemainingTicks = player.getUseItemRemainingTicks();
        hands.handRenderSelection = HandRenderSelection.RENDER_BOTH_HANDS;
        hands.mainHandHeight = hands.oldMainHandHeight = hands.offHandHeight = hands.oldOffHandHeight = 1;
        hands.hasMainHandMapData = hands.hasOffHandMapData = false;
        var right = player.getMainArm() == HumanoidArm.RIGHT;
        var leftContext = ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
        var rightContext = ItemDisplayContext.FIRST_PERSON_RIGHT_HAND;
        var resolver = client.getItemModelResolver();
        resolver.updateForLiving(hands.mainHandRenderState, hands.mainHandItem, right ? rightContext : leftContext, player);
        resolver.updateForLiving(hands.offHandRenderState, hands.offHandItem, right ? leftContext : rightContext, player);
    }
}
