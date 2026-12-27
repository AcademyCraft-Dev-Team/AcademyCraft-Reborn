package org.academy.api.client.render.vfxgraph.runtime;

import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import org.academy.AcademyCraft;
import org.slf4j.Logger;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

@EventBusSubscriber(Dist.CLIENT)
public final class VfxGraphAssetLoader implements PreparableReloadListener {
    private static final Logger LOGGER = AcademyCraft.getLogger();
    public static final VfxGraphAssetLoader INSTANCE = new VfxGraphAssetLoader();

    private static final String DIRECTORY = "vfxgraph";
    private static final Gson GSON = new Gson();

    private VfxGraphAssetLoader() {
    }

    @SubscribeEvent
    public static void onAddReloadListener(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(INSTANCE);
    }

    @Override
    public CompletableFuture<Void> reload(
            PreparationBarrier preparationBarrier,
            ResourceManager manager,
            ProfilerFiller preparationProfiler,
            ProfilerFiller reloadProfiler,
            Executor taskExecutor,
            Executor reloadExecutor
    ) {
        var resources = manager.listResources(DIRECTORY,
                path -> path.getPath().endsWith(".json") && !path.getPath().endsWith(".editor.json"));
        return CompletableFuture.supplyAsync(() -> {
                    var parsed = new LinkedHashMap<ResourceLocation, JsonObject>();
                    for (var entry : resources.entrySet()) {
                        try (var reader = entry.getValue().openAsReader()) {
                            parsed.put(entry.getKey(), GSON.fromJson(reader, JsonObject.class));
                        } catch (Exception exception) {
                            LOGGER.error("Unable to parse vfx graph asset: {}", entry.getKey(), exception);
                        }
                    }
                    return parsed;
                }, taskExecutor)
                .thenCompose(preparationBarrier::wait)
                .thenAccept(VfxGraphAssetLoader::applyOnMainThread);
    }

    private static void applyOnMainThread(Map<ResourceLocation, JsonObject> parsed) {
        if (parsed.isEmpty()) return;

        var manager = VfxGraphManager.INSTANCE;
        manager.invalidateAll();
        for (var entry : parsed.entrySet()) {
            var id = entry.getKey();
            if (id.getPath().endsWith(".json")) {
                id = ResourceLocation.fromNamespaceAndPath(id.getNamespace(), id.getPath().substring(0, id.getPath().length() - 5));
            }
            manager.registerAsset(id, entry.getValue());
        }
    }
}
