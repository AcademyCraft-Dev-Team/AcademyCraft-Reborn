package org.academy.api.common.structure;

import static org.academy.AcademyCraft.STRUCTURES;

import net.minecraft.server.level.ServerPlayer;

public final class StructureProjectileFlight {
    public static final double MAX_DISTANCE = 64;
    private StructureProjectileFlight() {}

    public static boolean canObserveKinetic(ServerPlayer actor, StructureRef source) {
        return STRUCTURES.controls().canObserveKinetic(actor, source);
    }

    public static boolean observeKinetic(ServerPlayer actor, StructureRef source, int tier) {
        return STRUCTURES.controls().observeKinetic(actor, source, tier);
    }

    public static boolean active(net.minecraft.server.MinecraftServer server, StructureRef source) {
        return STRUCTURES.controls().active(server, source);
    }
}
