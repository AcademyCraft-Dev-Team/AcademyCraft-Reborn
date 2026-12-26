package org.academy.internal.server.commands;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.resources.Identifier;
import org.academy.AcademyCraft;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AcademyCraftCommandTest {
    @Test
    void levelCommandUsesPlayableAbilityLevelRange() throws CommandSyntaxException {
        var argumentType = AcademyCraftCommand.abilityLevelArgument();

        var minimum = AcademyCraftCommand.MIN_COMMAND_ABILITY_LEVEL;
        var maximum = AcademyCraftCommand.MAX_COMMAND_ABILITY_LEVEL;
        assertEquals(minimum, argumentType.parse(new StringReader(Integer.toString(minimum))));
        assertEquals(maximum, argumentType.parse(new StringReader(Integer.toString(maximum))));
        assertThrows(CommandSyntaxException.class, () -> argumentType.parse(new StringReader(Integer.toString(minimum - 1))));
        assertThrows(CommandSyntaxException.class, () -> argumentType.parse(new StringReader(Integer.toString(maximum + 1))));
    }

    @Test
    void nonOperatorsCanOnlyResetTheirCategoryToLevelZero() {
        assertTrue(AcademyCraftCommand.canSetAbilityCategory(
                AcademyCraft.academy("level0"), false));
        assertFalse(AcademyCraftCommand.canSetAbilityCategory(
                AcademyCraft.academy("test_construction"), false));
        assertFalse(AcademyCraftCommand.canSetAbilityCategory(
                Identifier.withDefaultNamespace("level0"), false));
    }

    @Test
    void operatorsCanSetEveryRegisteredNamespace() {
        assertTrue(AcademyCraftCommand.canSetAbilityCategory(
                AcademyCraft.academy("test_construction"), true));
        assertTrue(AcademyCraftCommand.canSetAbilityCategory(
                Identifier.fromNamespaceAndPath("example", "custom"), true));
    }

    @Test
    void propsResetIsRegisteredWithoutAnOperatorRequirement() {
        var props = AcademyCraftCommand.propsCommands().build();
        var reset = props.getChild("reset");
        assertNotNull(reset);
        assertTrue(props.getRequirement().test(null));
        assertTrue(reset.getRequirement().test(null));
    }
}
