package org.academy.internal.client.structure;

import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;

public final class NativeStructureInputSync {
    private NativeStructureInputSync() {
    }

    public static boolean send(Minecraft minecraft) {
        var player = minecraft.player;
        if (player == null || player.isPassenger() || minecraft.getCameraEntity() != player) return false;
        player.connection.send(new ServerboundSetCarriedItemPacket(player.getInventory().getSelectedSlot()));
        player.connection.send(new ServerboundMovePlayerPacket.Rot(player.getYRot(), player.getXRot(),
                player.onGround(), player.horizontalCollision));
        return true;
    }
}
