package org.academy.internal.client.structure;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import org.academy.internal.client.ability.mentalout.MentalIntrusionClientState;
import org.academy.internal.client.ability.mentalout.PlayerControlClientState;
import org.jspecify.annotations.Nullable;

public record StructureInput(Minecraft client, ClientLevel level, LocalPlayer player, MultiPlayerGameMode gameMode) {
    public static @Nullable StructureInput capture(Minecraft client) {
        var level = client.level;
        var player = client.player;
        var gameMode = client.gameMode;
        if (level == null || player == null || gameMode == null) return null;
        return new StructureInput(client, level, player, gameMode);
    }

    public boolean current() {
        return client.level == level && client.player == player && client.gameMode == gameMode;
    }

    public boolean canMine() {
        if (!current() || client.gui.screen() != null || client.getCameraEntity() != player
                || !player.isAlive() || player.isSpectator() || player.isPassenger()
                || !player.getAbilities().mayBuild || player.isHandsBusy() || player.isUsingItem()
                || MentalIntrusionClientState.blocksWorldInteraction()
                || PlayerControlClientState.blocksWorldInteraction(false) || !current()) return false;
        var held = player.getMainHandItem();
        return held.isItemEnabled(level.enabledFeatures()) && !held.has(DataComponents.PIERCING_WEAPON)
                && !player.cannotAttackWithItem(held, 0);
    }
}
