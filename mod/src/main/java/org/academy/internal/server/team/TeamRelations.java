package org.academy.internal.server.team;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

public final class TeamRelations {
    private TeamRelations() {
    }

    public static boolean areTeammates(Entity first, Entity second) {
        if (first == second) return true;
        var vanillaTeam = first.getTeam();
        if (vanillaTeam != null && vanillaTeam == second.getTeam()) return true;
        if (!(first instanceof ServerPlayer firstPlayer)
                || !(second instanceof ServerPlayer secondPlayer)) return false;
        var server = firstPlayer.level().getServer();
        return AcademyTeamData.get(server).areTeammates(
                firstPlayer.getUUID(), secondPlayer.getUUID());
    }

    public static boolean areTeammates(Player first, Player second) {
        return areTeammates((Entity) first, second);
    }

    public static boolean areAllied(Entity first, Entity second) {
        if (org.academy.internal.server.terminal.ControlTerminal.shareFaction(first, second)) return true;
        if (areTeammates(first, second)) return true;
        return first.isAlliedTo(second);
    }
}
