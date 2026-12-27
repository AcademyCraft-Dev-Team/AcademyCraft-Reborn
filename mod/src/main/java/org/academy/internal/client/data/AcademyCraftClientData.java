package org.academy.internal.client.data;

import net.minecraft.data.advancements.AdvancementProvider;
import net.minecraft.data.loot.LootTableProvider;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.data.event.GatherDataEvent;
import org.misaka.MisakaNetwork;

import java.util.List;
import java.util.Set;

@EventBusSubscriber(Dist.CLIENT)
public final class AcademyCraftClientData {
    private AcademyCraftClientData() {
    }

    @SubscribeEvent
    public static void dataSetup(GatherDataEvent event) {
        var generator = event.getGenerator();
        var output = generator.getPackOutput();
        var registries = event.getLookupProvider();
        generator.addProvider(event.includeClient(), new AcademyCraftModelProvider(output, event.getExistingFileHelper()));
        generator.addProvider(event.includeServer(), new LootTableProvider(
                output,
                Set.of(),
                List.of(new LootTableProvider.SubProviderEntry(AcademyCraftBlockLootProvider::new, LootContextParamSets.BLOCK)),
                registries
        ));
        generator.addProvider(event.includeServer(), new AdvancementProvider(
                output, registries, List.of(new AcademyCraftAdvancementProvider())
        ));
        generator.addProvider(event.includeServer(), new AcademyCraftRecipeProvider(output, registries));
        MisakaNetwork.shutdownExecutorService();
    }
}
