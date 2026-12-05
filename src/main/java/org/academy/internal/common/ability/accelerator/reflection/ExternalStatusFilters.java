package org.academy.internal.common.ability.accelerator.reflection;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.server.ability.VectorDefenseProtection;
import org.academy.api.server.ability.accelerator.ExternalStatusFilter.Status;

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
        return STATUSES.get(status.id()) == status && VectorDefenseProtection.blocksExternalStatus(target, status);
    }
}
