package org.academy.api.common.entitycontrol;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.util.WeakHashMap;

public final class WorkScheduling {
    private static final WeakHashMap<MinecraftServer, WorkBudget> BUDGETS = new WeakHashMap<>();

    private WorkScheduling() {
    }

    public static WorkBudget budget(MinecraftServer server) {
        var budget = BUDGETS.computeIfAbsent(server, ignored -> new WorkBudget());

        budget.beginTick(Integer.toUnsignedLong(server.getTickCount()));
        return budget;
    }

    public static WorkBudget budget(ServerLevel level) {
        return budget(level.getServer());
    }

    public static void clear(MinecraftServer server) {
        BUDGETS.remove(server);
    }
}
