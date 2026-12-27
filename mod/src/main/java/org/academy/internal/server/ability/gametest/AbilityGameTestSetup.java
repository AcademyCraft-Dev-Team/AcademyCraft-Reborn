package org.academy.internal.server.ability.gametest;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.server.level.ServerPlayer;
import org.academy.api.common.ability.AbilityCategory;
import org.academy.internal.server.ability.AbilitySystemServer;

public final class AbilityGameTestSetup {
    private AbilityGameTestSetup() {
    }

    public static void initialize(GameTestHelper helper, ServerPlayer player, AbilityCategory category, int level, float capacity) {
        if (!(helper.getLevel().getServer() instanceof GameTestServer) || player.serverLevel() != helper.getLevel()) {
            throw new IllegalStateException("Expected a player in the GameTest server level");
        }
        var system = AbilitySystemServer.getSystem(player);
        var id = player.getUUID();
        system.setPlayerAbilityCategory(id, category);
        system.setPlayerLevel(id, level);
        system.setPlayerBaseMaxCP(id, capacity);
        system.setPlayerAvailableCP(id, capacity);
        helper.assertTrue(system.getPlayerAbilityCategory(id) == category, "Failed to initialize test category");
    }
}
