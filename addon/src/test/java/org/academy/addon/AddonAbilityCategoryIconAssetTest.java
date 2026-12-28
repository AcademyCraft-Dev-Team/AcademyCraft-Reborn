package org.academy.addon;

import net.minecraft.resources.ResourceLocation;
import org.academy.addon.client.AddonResources;
import org.academy.addon.common.mentalout.Mentalout;
import org.academy.api.client.resources.R;
import org.academy.api.common.ability.AbilityCategory;
import org.junit.jupiter.api.Test;

import java.util.List;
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

    @Test
    void legacyGuiAliasesStayIdenticalToCanonicalCategoryIcons() throws Exception {
        var aliases = List.of(
                new IconAlias(R.textures.ability.accelerator.icon, R.textures.gui.icon.icon_accelerator),
                new IconAlias(R.textures.ability.electromaster.icon, R.textures.gui.icon.icon_electromaster),
                new IconAlias(R.textures.ability.meltdowner.icon, R.textures.gui.icon.icon_meltdowner),
                new IconAlias(R.textures.ability.teleport.icon, R.textures.gui.icon.icon_teleporter)
        );

        for (var alias : aliases) {
            assertArrayEquals(iconBytes(alias.canonical()), iconBytes(alias.legacy()),
                    "legacy category icon must match " + alias.canonical());
        }
    }

    private byte[] iconBytes(ResourceLocation icon) throws Exception {
        var resourcePath = "/assets/" + icon.getNamespace() + "/" + icon.getPath();
        try (var stream = getClass().getResourceAsStream(resourcePath)) {
            assertNotNull(stream, "missing category icon " + resourcePath);
            return stream.readAllBytes();
        }
    }

    private record IconAlias(ResourceLocation canonical, ResourceLocation legacy) {
    }
}
