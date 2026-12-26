package org.academy.internal.server.team;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;

class TeamRelationsTest {
    @Test
    void absentEntitiesAreNotTeammates() {
        assertFalse(TeamRelations.areTeammates((Entity) null, null));
        assertFalse(TeamRelations.areTeammates((Player) null, null));
    }

    @Test
    void absentEntitiesAreNotAllied() {
        assertFalse(TeamRelations.areAllied(null, null));
    }
}
