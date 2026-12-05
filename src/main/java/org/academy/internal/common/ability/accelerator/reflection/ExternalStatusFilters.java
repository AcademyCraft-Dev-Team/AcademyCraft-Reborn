package org.academy.internal.common.ability.accelerator.reflection;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.server.ability.accelerator.ExternalStatusFilter.Status;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.skills.lv4.ReflectionFilter;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

public final class ExternalStatusFilters {
    private static final ConcurrentMap<Identifier, Status> STATUSES = new ConcurrentHashMap<>();

    private ExternalStatusFilters() {
    }

    public static Status register(Status status) {
        Objects.requireNonNull(status);
        var previous = STATUSES.putIfAbsent(status.id(), status);
        if (previous == null) return status;
        if (previous.equals(status)) return previous;
        throw new IllegalArgumentException("Conflicting external reflection status: " + status.id());
    }

    public static List<Status> statuses() {
        return List.copyOf(STATUSES.values());
    }

    public static boolean contains(Identifier id) {
        return STATUSES.containsKey(id);
    }

    public static boolean blocks(LivingEntity target, Status status) {
        return target instanceof ServerPlayer player
                && player.level().getServer().isSameThread()
                && STATUSES.get(status.id()) == status
                && Skills.REFLECTION_FILTER.get().isEnabled(player)
                && VectorReflection.Server.isActive(player)
                && ReflectionFilter.shouldBlockExternalStatus(player, status);
    }
}
