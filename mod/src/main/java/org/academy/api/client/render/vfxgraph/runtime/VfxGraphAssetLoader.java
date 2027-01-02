package org.academy.api.client.render.vfxgraph.runtime;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import org.academy.AcademyCraft;
import org.slf4j.Logger;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

@EventBusSubscriber(Dist.CLIENT)
public final class VfxGraphAssetLoader implements PreparableReloadListener {
    public static final VfxGraphAssetLoader INSTANCE = new VfxGraphAssetLoader();
    private static final Logger LOGGER = AcademyCraft.getLogger();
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
            ResourceManager resourcesManager,
            ProfilerFiller preparationProfiler,
            ProfilerFiller reloadProfiler,
            Executor taskExecutor,
            Executor reloadExecutor
    ) {
        var manager = VfxGraphManager.INSTANCE;
        var resources = resourcesManager.listResources(DIRECTORY,
                path -> path.getPath().endsWith(".json") && !path.getPath().endsWith(".editor.json"));
        return CompletableFuture.supplyAsync(() -> {
                    var prepared = new LinkedHashMap<ResourceLocation, VfxGraphManager.Definition>();
                    for (var entry : resources.entrySet()) {
                        try (var reader = entry.getValue().openAsReader()) {
                            var json = Objects.requireNonNull(GSON.fromJson(reader, JsonObject.class));
                            prepared.put(entry.getKey(), manager.decode(json));
                        } catch (Exception exception) {
                            LOGGER.error("Unable to prepare vfx graph asset: {}", entry.getKey(), exception);
                        }
                    }
                    return prepared;
                }, taskExecutor)
                .thenCompose(preparationBarrier::wait)
                .thenAcceptAsync(prepared -> manager.replacePack(resources.keySet(), prepared), reloadExecutor);
    }
}
