package org.academy.addon;

import org.academy.addon.registry.AddonAbilityProfiles;
import org.academy.internal.common.ability.development.*;

import org.academy.internal.common.ability.accelerator.Accelerator;
import org.academy.internal.common.ability.aeromanip.Aeromanip;
import org.academy.addon.common.darkmatter.Darkmatter;
import org.academy.internal.common.ability.electromaster.Electromaster;
import org.academy.internal.common.ability.meltdowner.Meltdowner;
import org.academy.addon.common.mentalout.Mentalout;
import org.academy.internal.common.ability.teleport.Teleport;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AddonAbilityDevelopmentProfilesTest {
    @Test
    void activeCategoriesUseOnlyActiveProfiles() {
        var attached = List.of(
                new Accelerator().getDevelopmentProfile().orElseThrow(),
                new Electromaster().getDevelopmentProfile().orElseThrow(),
                new Teleport().getDevelopmentProfile().orElseThrow(),
                new Meltdowner().getDevelopmentProfile().orElseThrow(),
                new Aeromanip().getDevelopmentProfile().orElseThrow(),
                new Darkmatter().getDevelopmentProfile().orElseThrow(),
                new Mentalout().getDevelopmentProfile().orElseThrow()
        );

        var expected = new java.util.ArrayList<>(AbilityDevelopmentProfiles.activeProfiles());
        expected.add(AddonAbilityProfiles.MATTER_PROFILE);
        expected.add(AddonAbilityProfiles.CONTROL_PROFILE);
        assertEquals(expected, attached);
        expected.addAll(AbilityDevelopmentProfiles.reservedProfiles());
        assertEquals(10, new java.util.HashSet<>(expected).size());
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
