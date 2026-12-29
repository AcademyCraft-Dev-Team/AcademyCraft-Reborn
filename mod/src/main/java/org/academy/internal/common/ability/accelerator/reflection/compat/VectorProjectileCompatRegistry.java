package org.academy.internal.common.ability.accelerator.reflection.compat;

import org.jspecify.annotations.Nullable;
import java.util.HashMap;
import com.mojang.serialization.JsonOps;
import com.google.gson.JsonElement;
import com.google.gson.Gson;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.EntityType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import org.academy.AcademyCraft;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@EventBusSubscriber
public final class VectorProjectileCompatRegistry extends
        SimpleJsonResourceReloadListener {
    private static final VectorProjectileCompatRegistry INSTANCE =
            new VectorProjectileCompatRegistry();
    private static volatile Set<ResourceLocation> ownerlessPeerCollisionSuppressedTypes = Set.of();

    private VectorProjectileCompatRegistry() {
        super(new Gson(), "academy_vector_projectile_compat");
    }

    @SubscribeEvent
    public static void registerReloadListener(AddReloadListenerEvent event) {
        event.addListener(INSTANCE);
    }

    public static boolean suppressesOwnerlessPeerCollision(@Nullable EntityType<?> type) {
        return type != null && ownerlessPeerCollisionSuppressedTypes.contains(
                BuiltInRegistries.ENTITY_TYPE.getKey(type));
    }

    @Override
    protected void apply(
            Map<ResourceLocation, JsonElement> resources,
            ResourceManager resourceManager,
            ProfilerFiller profiler
    ) {
        var prepared = new HashMap<ResourceLocation, VectorProjectileCompatProfile>();
        resources.forEach((id, json) -> VectorProjectileCompatProfile.CODEC.parse(JsonOps.INSTANCE, json)
                .resultOrPartial(message -> AcademyCraft.LOGGER.error("Invalid vector profile {}: {}", id, message))
                .ifPresent(profile -> prepared.put(id, profile)));
        ownerlessPeerCollisionSuppressedTypes = prepared.values().stream()
                .filter(VectorProjectileCompatProfile::suppressOwnerlessPeerCollision)
                .flatMap(profile -> profile.entityTypes().stream())
                .collect(Collectors.toUnmodifiableSet());
        AcademyCraft.LOGGER.info(
                "Loaded {} vector projectile compatibility collision guards",
                ownerlessPeerCollisionSuppressedTypes.size());
    }
}
