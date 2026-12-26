package org.academy.internal.client.data;

import net.minecraft.core.registries.Registries;
import net.minecraft.data.advancements.AdvancementProvider;
import net.minecraft.data.loot.LootTableProvider;
import net.minecraft.data.recipes.RecipeProvider;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.data.event.GatherDataEvent;
import net.neoforged.neoforge.data.event.GatherDataRegistryEntriesEvent;
import org.misaka.MisakaNetwork;

import java.util.List;
import java.util.Set;

@EventBusSubscriber(Dist.CLIENT)
public final class AcademyCraftClientData {
    private AcademyCraftClientData() {
    }

    @SubscribeEvent
    public static void dataSetup(GatherDataEvent.Client event) {
        event.addProvider(AcademyCraftModelProvider::new);
        MisakaNetwork.shutdownExecutorService();
    }

    @SubscribeEvent
    public static void registryEntries(GatherDataRegistryEntriesEvent event) {
        event.add(Registries.LOOT_TABLE, new LootTableProvider(
                Set.of(),
                List.of(new LootTableProvider.SubProviderEntry(
                        AcademyCraftBlockLootProvider::new,
                        LootContextParamSets.BLOCK
                ))
        ));
        event.add(Registries.ADVANCEMENT, new AdvancementProvider(
                List.of(AcademyCraftAdvancementProvider::new)
        ));
        event.add(RecipeProvider.asBootstrap(AcademyCraftRecipeProvider::new));
    }
}
