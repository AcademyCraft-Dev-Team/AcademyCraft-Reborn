package org.academy.addon;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AcademyAddonMetadataTest {
    @Test
    void modIdMatchesExpectedIdentifier() {
        assertEquals("academy_addon", AcademyAddon.MOD_ID);
    }
}
