package org.academy.addon.client.mentalout;

import org.academy.AcademyCraft;
import org.academy.addon.registry.AddonAbilityProfiles;
import org.academy.api.common.ability.AbilityCategoryNames;
import org.academy.api.common.ability.program.ProgramValueTypes;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;

import static org.academy.AcademyPresentation.PROGRAM_EDITORS;
import static org.junit.jupiter.api.Assertions.*;

class ModularProgramScreenPaletteTest {
    @Test
    void everyAbilityCategoryUsesItsOwnRequestedAccent() {
        var categories = List.of(
                AbilityCategoryNames.ACCELERATOR,
                AbilityCategoryNames.MELTDOWNER,
                AddonAbilityProfiles.DARKMATTER,
                AbilityCategoryNames.AEROMANIP,
                AbilityCategoryNames.ELECTROMASTER,
                AddonAbilityProfiles.MENTALOUT,
                AbilityCategoryNames.TELEPORT
        );
        var colors = new HashSet<Integer>();
        for (var category : categories) {
            colors.add(PROGRAM_EDITORS.categoryAccent(AcademyCraft.academy(category)));
        }
        assertEquals(categories.size(), colors.size());
    }

    @Test
    void compatibleEntityFamiliesShareColorsAndSemanticTypesRemainDistinct() {
        assertEquals(
                PROGRAM_EDITORS.portColor(ProgramValueTypes.ENTITY_REFERENCE),
                PROGRAM_EDITORS.portColor(ProgramValueTypes.LIVING_ENTITY_REFERENCE)
        );
        assertEquals(
                PROGRAM_EDITORS.portColor(ProgramValueTypes.ENTITY_SET),
                PROGRAM_EDITORS.portColor(ProgramValueTypes.LIVING_ENTITY_SET)
        );
        var colors = new HashSet<Integer>();
        for (var type : List.of(
                ProgramValueTypes.FLOW,
                ProgramValueTypes.BOOLEAN,
                ProgramValueTypes.INTEGER,
                ProgramValueTypes.BIG_INTEGER,
                ProgramValueTypes.FLOAT,
                ProgramValueTypes.DIRECTION,
                ProgramValueTypes.WORLD_POSITION,
                ProgramValueTypes.BLOCK_POSITION,
                ProgramValueTypes.ENTITY_REFERENCE
        )) {
            colors.add(PROGRAM_EDITORS.portColor(type));
        }
        assertTrue(colors.size() >= 8);
    }

    @Test
    void longConfigurationSignaturesRequestAFullValueAndExpandTheInspectorRow() {
        assertTrue(PROGRAM_EDITORS.configurationOptionNeedsTooltip(180.0f, 60));
        assertFalse(PROGRAM_EDITORS.configurationOptionNeedsTooltip(40.0f, 200));
        assertFalse(PROGRAM_EDITORS.configurationOptionNeedsTooltip(0.0f, 60));
        assertTrue(PROGRAM_EDITORS.expandedConfigurationRowHeight(2)
                > PROGRAM_EDITORS.expandedConfigurationRowHeight(0));
        assertTrue(PROGRAM_EDITORS.expandedConfigurationRowHeight(4)
                > PROGRAM_EDITORS.expandedConfigurationRowHeight(2));
    }
}
