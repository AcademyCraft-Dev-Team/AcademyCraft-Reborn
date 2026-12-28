package org.academy.internal.common.ability.accelerator.reflection.compat;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import com.mojang.serialization.JsonOps;
import com.google.gson.JsonElement;
import com.google.gson.Gson;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.damagesource.DamageSource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import org.academy.AcademyCraft;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@EventBusSubscriber
public final class VectorCompatProfileRegistry extends SimpleJsonResourceReloadListener {
    private static final VectorCompatProfileRegistry INSTANCE = new VectorCompatProfileRegistry();
    private static volatile List<ProfileEntry> profiles = List.of();
    private static volatile VectorCompatibilityMode mode = VectorCompatibilityMode.SAFE;

    private VectorCompatProfileRegistry() {
        super(new Gson(), "academy_vector_compat");
    }

    @SubscribeEvent
    public static void registerReloadListener(AddReloadListenerEvent event) {
        event.addListener(INSTANCE);
    }

    public static Optional<ProfileEntry> find(DamageSource source) {
        return profiles.stream()
                .filter(entry -> entry.profile().matches(source))
                .findFirst();
    }

    public static List<ProfileEntry> profiles() {
        return profiles;
    }

    public static VectorCompatibilityMode mode() {
        return mode;
    }

    public static void setMode(@Nullable VectorCompatibilityMode newMode) {
        mode = newMode == null ? VectorCompatibilityMode.SAFE : newMode;
    }

    @Override
    protected void apply(
            Map<ResourceLocation, JsonElement> resources,
            ResourceManager resourceManager,
            ProfilerFiller profiler
    ) {
        var prepared = new HashMap<ResourceLocation, VectorCompatProfile>();
        resources.forEach((id, json) -> VectorCompatProfile.CODEC.parse(JsonOps.INSTANCE, json)
                .resultOrPartial(message -> AcademyCraft.LOGGER.error("Invalid vector profile {}: {}", id, message))
                .ifPresent(profile -> prepared.put(id, profile)));
        profiles = prepared.entrySet().stream()
                .map(entry -> new ProfileEntry(entry.getKey(), entry.getValue()))
                .sorted(Comparator
                        .<ProfileEntry>comparingInt(entry -> entry.profile().deny() ? 1 : 0)
                        .reversed()
                        .thenComparing(
                                Comparator.comparingInt((ProfileEntry entry) -> entry.profile().priority())
                                        .reversed()
                        ))
                .toList();
        AcademyCraft.LOGGER.info("Loaded {} vector compatibility profiles", profiles.size());
    }

    public record ProfileEntry(ResourceLocation id, VectorCompatProfile profile) {
    }
}
