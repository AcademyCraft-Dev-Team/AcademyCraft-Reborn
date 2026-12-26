package org.academy.internal.server.commands;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandBox;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.permissions.PermissionSet;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

final class AcademyTeamsCommandTest {
    @Test
    void selfServiceTeamsDoNotRequireOperatorPermission() {
        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        AcademyTeamsCommand.register(dispatcher);
        var teams = dispatcher.getRoot().getChild("teams");
        var requirement = CommandBox.convertNodePermissionCheck(teams.getRequirement());
        assertTrue(requirement.test(() -> PermissionSet.NO_PERMISSIONS));
    }
}
