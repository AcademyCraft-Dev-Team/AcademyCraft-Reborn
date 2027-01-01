package org.academy.internal.common.structure.space;

import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;
import org.jspecify.annotations.Nullable;

import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

public final class NativeStructureStorageErrors {
    private static final Map<MinecraftServer, Set<Identifier>> FAILURES = new IdentityHashMap<>();

    private NativeStructureStorageErrors() {
    }

    public static void reported(MinecraftServer server, @Nullable RegionStorageInfo storageInfo) {
        if (storageInfo == null || storageInfo.dimension() == null
                || !NativeStructureDimensions.isStorageLevel(storageInfo.dimension())) return;
        synchronized (FAILURES) {
            FAILURES.computeIfAbsent(server, ignored -> new HashSet<>()).add(storageInfo.dimension().identifier());
        }
    }

    public static boolean failed(ServerLevel level) {
        synchronized (FAILURES) {
            return FAILURES.getOrDefault(level.getServer(), Set.of()).contains(level.dimension().identifier());
        }
    }

    public static void clear(MinecraftServer server) {
        synchronized (FAILURES) {
            FAILURES.remove(server);
        }
    }

}
