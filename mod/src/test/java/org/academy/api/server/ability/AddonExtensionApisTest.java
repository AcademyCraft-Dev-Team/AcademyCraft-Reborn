package org.academy.api.server.ability;

import net.minecraft.resources.ResourceLocation;
import org.academy.api.client.ability.ClientAddonHooks;
import org.academy.api.server.command.CommandExtensions;
import org.academy.api.server.damage.DamageRuleExtensions;
import org.academy.internal.server.world.level.storage.PlayerData;
import org.academy.internal.server.world.level.storage.WorldData;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AddonExtensionApisTest {
    private static final class SampleAddonState {
        int points;
        boolean repaired;

        boolean repair() {
            if (points < 0) {
                points = 0;
                repaired = true;
                return true;
            }
            return false;
        }
    }

    @Test
    void playerExtensionDataRoundTripsAndPreservesUnknownAddonJson() {
        var key = PlayerExtensionData.register(
                ResourceLocation.fromNamespaceAndPath("academy_addon", "test_state"),
                SampleAddonState.class,
                SampleAddonState::new,
                SampleAddonState::repair
        );

        var gson = WorldData.createGson();
        var world = new WorldData();
        var playerId = UUID.randomUUID();
        var playerData = new PlayerData();
        var state = playerData.getExtension(key);
        state.points = 42;
        world.getPlayers().put(playerId, playerData);
        world.prepareForSave(gson);

        var json = gson.toJson(world);
        assertTrue(json.contains("academy_addon:test_state"));

        var reloaded = gson.fromJson(json, WorldData.class);
        var restored = reloaded.getPlayers().get(playerId).getExtension(key);
        assertEquals(42, restored.points);
        assertFalse(restored.repaired);
    }

    @Test
    void clientAndServerHookRegistriesAcceptNeutralCallbacks() {
        var categoryId = ResourceLocation.fromNamespaceAndPath("academy_addon", "test_badge");
        ClientAddonHooks.registerCategoryHudBadge(categoryId, () -> "α50% β50%");
        assertTrue(ClientAddonHooks.hasCategoryHudBadge(categoryId));
        assertEquals("α50% β50%", ClientAddonHooks.categoryHudBadge(categoryId));

        assertNotNull(DamageRuleExtensions.incomingRules(DamageRuleExtensions.IncomingStage.BEFORE_VECTOR_BOUNDARY));
        assertNotNull(CommandExtensions.debugSubcommands());
    }
}
