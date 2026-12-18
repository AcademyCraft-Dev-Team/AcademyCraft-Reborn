package org.academy.internal.common.time;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import org.jspecify.annotations.Nullable;

public final class TemporalPlayerImmunity {
    private TemporalPlayerImmunity() {
    }

    public static boolean isAutomatic(@Nullable Entity entity) {
        if (!(entity instanceof Player player)) return false;

        if (player instanceof ServerPlayer serverPlayer && serverPlayer.gameMode == null) return false;
        var mode = player.gameMode();
        return mode == GameType.CREATIVE || mode == GameType.SPECTATOR;
    }
}
