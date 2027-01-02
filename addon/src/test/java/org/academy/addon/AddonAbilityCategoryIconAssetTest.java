package org.academy.addon;

import org.academy.addon.client.AddonResources;
import org.academy.addon.common.mentalout.Mentalout;
import org.academy.api.common.ability.AbilityCategory;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;

import static org.junit.jupiter.api.Assertions.*;

class AddonAbilityCategoryIconAssetTest {
    @Test
    void developerUsesEachCategoryCanonicalSixtyFourPixelIcon() throws Exception {
        AbilityCategory category = new Mentalout();
        var icon = AddonResources.textures.ability.mentalout.icon;
        assertEquals(icon, category.getIcon());
        var resourcePath = "/assets/" + icon.getNamespace() + "/" + icon.getPath();
        try (var stream = getClass().getResourceAsStream(resourcePath)) {
            assertNotNull(stream, "missing category icon " + resourcePath);
            var image = ImageIO.read(stream);
            assertNotNull(image, "invalid PNG category icon " + resourcePath);
            assertEquals(64, image.getWidth(), "unexpected icon width " + resourcePath);
            assertEquals(64, image.getHeight(), "unexpected icon height " + resourcePath);
            assertTrue(image.getColorModel().hasAlpha(), "category icon must preserve transparency");
        }
    }
}
