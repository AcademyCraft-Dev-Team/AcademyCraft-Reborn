package org.academy.api.server.ability.accelerator;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.LivingEntity;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.BiPredicate;

public final class ExternalStatusFilter {
    private static final ConcurrentMap<ResourceLocation, Status> STATUSES = new ConcurrentHashMap<>();
    private static volatile BiPredicate<LivingEntity, Status> policy = (target, status) -> false;

    private ExternalStatusFilter() {
    }

    public record Status(ResourceLocation id, MobEffectCategory category, String translationKey) {
        public Status {
            Objects.requireNonNull(id);
            Objects.requireNonNull(category);
            Objects.requireNonNull(translationKey);
        }
    }

    public static Status register(Status status) {
        var previous = STATUSES.putIfAbsent(status.id(), status);
        if (previous == null) return status;
        if (previous.equals(status)) return previous;
        throw new IllegalArgumentException("Conflicting external reflection status: " + status.id());
    }

    public static List<Status> statuses() {
        return List.copyOf(STATUSES.values());
    }

    public static boolean contains(ResourceLocation id) {
        return STATUSES.containsKey(id);
    }

    public static void registerPolicy(BiPredicate<LivingEntity, Status> filter) {
        policy = Objects.requireNonNull(filter);
    }

    public static boolean blocks(LivingEntity target, Status status) {
        return STATUSES.get(status.id()) == status && policy.test(target, status);
    }
}
