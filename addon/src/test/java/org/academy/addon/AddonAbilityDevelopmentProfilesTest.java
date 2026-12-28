package org.academy.addon;

import org.academy.addon.common.darkmatter.Darkmatter;
import org.academy.addon.common.mentalout.Mentalout;
import org.academy.addon.registry.AddonAbilityProfiles;
import org.academy.api.common.ability.development.AbilityDevelopmentProfiles;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static org.academy.AcademyServices.ABILITY_TESTS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AddonAbilityDevelopmentProfilesTest {
    @Test
    void activeCategoriesUseOnlyActiveProfiles() {
        var attached = new ArrayList<>(ABILITY_TESTS.builtinProfiles());
        attached.addAll(List.of(
                new Darkmatter().getDevelopmentProfile().orElseThrow(),
                new Mentalout().getDevelopmentProfile().orElseThrow()
        ));

        var expected = new ArrayList<>(AbilityDevelopmentProfiles.activeProfiles());
        expected.add(AddonAbilityProfiles.MATTER_PROFILE);
        expected.add(AddonAbilityProfiles.CONTROL_PROFILE);
        assertEquals(expected, attached);
        expected.addAll(AbilityDevelopmentProfiles.reservedProfiles());
        assertEquals(10, new HashSet<>(expected).size());
        for (var source : expected) {
            assertEquals(44.0, source.magnitudeSquared(), 1.0E-9);
            for (var target : expected) {
                if (source != target) assertTrue(target.score(source::weight) <= 39.0 + 1.0E-9);
            }
        }
        assertTrue(AbilityDevelopmentProfiles.reservedProfiles().stream().noneMatch(attached::contains));
    }

    @Test
    void darkMatterUsesLessMuscleThanElectricalAbilities() {
        var darkMatter = AddonAbilityProfiles.MATTER_PROFILE.muscleStrength();

        assertTrue(darkMatter < AbilityDevelopmentProfiles.ELECTROMASTER.muscleStrength());
        assertTrue(darkMatter < AbilityDevelopmentProfiles.MELTDOWNER.muscleStrength());
    }

}
