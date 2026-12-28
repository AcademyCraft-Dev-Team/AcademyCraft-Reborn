package org.academy.api.server.team;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.academy.internal.server.team.AcademyTeamData;
import org.academy.internal.server.terminal.ControlTerminal;
import org.jspecify.annotations.Nullable;

/** Unified team relation covering vanilla {@code /team} and Academy {@code /teams}. */
public final class TeamRelations {
    private TeamRelations() {
    }

    /** Missing entities, including unresolved owners, have no team relation. */
    public static boolean areTeammates(@Nullable Entity first, @Nullable Entity second) {
        if (first == null || second == null) return false;
        if (first == second) return true;
        var vanillaTeam = first.getTeam();
        if (vanillaTeam != null && vanillaTeam == second.getTeam()) return true;
        if (ControlTerminal.shareFaction(first, second)) return true;
        if (!(first instanceof ServerPlayer firstPlayer)
                || !(second instanceof ServerPlayer secondPlayer)) return false;
        var server = firstPlayer.level().getServer();
        return AcademyTeamData.get(server).areTeammates(
                firstPlayer.getUUID(), secondPlayer.getUUID());
    }

    public static boolean areTeammates(@Nullable Player first, @Nullable Player second) {
        return areTeammates((Entity) first, second);
    }

    /**
     * Unified gameplay alliance check for ability targeting.
     *
     * <p>This preserves entity-specific alliance rules (including mental-control relations and
     * owned entities) while also admitting members of the self-service {@code /teams} system.</p>
     */
    public static boolean areAllied(@Nullable Entity first, @Nullable Entity second) {
        if (first == null || second == null) return false;
        if (areTeammates(first, second)) return true;
        return first.isAlliedTo(second);
    }
}
