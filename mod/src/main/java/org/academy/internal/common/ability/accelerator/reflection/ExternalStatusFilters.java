package org.academy.internal.common.ability.accelerator.reflection;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.server.ability.accelerator.ExternalStatusFilter;
import org.academy.api.server.ability.accelerator.ExternalStatusFilter.Status;
import org.academy.internal.server.ability.VectorDefenseProtection;

import java.util.List;

public final class ExternalStatusFilters {
    private ExternalStatusFilters() {
    }

    public static void initialize() {
        ExternalStatusFilter.registerPolicy(VectorDefenseProtection::blocksExternalStatus);
    }

    public static Status register(Status status) {
        return ExternalStatusFilter.register(status);
    }

    public static List<Status> statuses() {
        return ExternalStatusFilter.statuses();
    }

    public static boolean contains(ResourceLocation id) {
        return ExternalStatusFilter.contains(id);
    }

    public static boolean blocks(LivingEntity target, Status status) {
        return ExternalStatusFilter.blocks(target, status);
    }
}
