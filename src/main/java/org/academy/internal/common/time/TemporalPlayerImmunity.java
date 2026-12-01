package org.academy.internal.common.time;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import org.jspecify.annotations.Nullable;

/** Built-in immunity is derived from the player's current game mode on either side. */
public final class TemporalPlayerImmunity {
    private TemporalPlayerImmunity() {
    }

    public static boolean isAutomatic(@Nullable Entity entity) {
        if (!(entity instanceof Player player)) return false;
        // Position hooks can run in the superclass constructor, before ServerPlayer sets its mode manager.
        if (player instanceof ServerPlayer serverPlayer && serverPlayer.gameMode == null) return false;
        var mode = player.gameMode();
        return mode == GameType.CREATIVE || mode == GameType.SPECTATOR;
    }
}
