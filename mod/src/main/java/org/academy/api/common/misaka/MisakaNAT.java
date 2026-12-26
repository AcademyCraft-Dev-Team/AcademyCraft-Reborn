package org.academy.api.common.misaka;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

public interface MisakaNAT {
    AtomicReference<@Nullable MisakaNAT> INSTALLED = new AtomicReference<>();
    AtomicReference<@Nullable MisakaNAT> TESTING_OVERRIDE = new AtomicReference<>();

    static MisakaNAT get() {
        var override = TESTING_OVERRIDE.get();
        if (override != null) {
            return override;
        }
        var installed = INSTALLED.get();
        return installed != null ? installed : NoopMisakaNAT.INSTANCE;
    }

    static void install(@Nullable MisakaNAT nat) {
        INSTALLED.set(nat);
    }

    static void testingInstall(@Nullable MisakaNAT nat) {
        TESTING_OVERRIDE.set(nat);
    }

    List<String> listAvailableNodes(ServerLevel level, BlockPos near);

    Optional<BlockPos> findNode(ServerLevel level, String nodeName);

    UUID resolveNetworkId(ServerLevel level, @Nullable BlockPos nodePos);

    default Optional<UUID> networkAt(ServerLevel level, BlockPos nodePos) {
        return Optional.empty();
    }

    boolean bindSisterToNode(ServerLevel level, UUID misakaUuid, BlockPos nodePos);

    boolean unbindSister(MinecraftServer server, UUID misakaUuid);

    boolean hasReconstructionWork(MinecraftServer server, BlockPos nodePos, @Nullable UUID except);

    int countNetworkSisters(ServerLevel level, BlockPos nodePos);

    List<UUID> listNetworkSisters(ServerLevel level, BlockPos nodePos, int offset, int limit);

    boolean canUseMisakaService(ServerLevel level, UUID networkId, BlockPos pos);
}
