package org.academy.api.common.structure;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.util.Optional;
import java.util.UUID;

import static org.academy.AcademyCraft.STRUCTURES;

public final class StructureTransactions {
    private StructureTransactions() {
    }

    public static StructureCaptureResult capture(ServerLevel host, StructureCaptureRequest request) {
        return STRUCTURES.world().capture(host, request);
    }

    public static Optional<StructureCaptureResult> poll(MinecraftServer server, UUID transactionId) {
        return STRUCTURES.world().poll(server, transactionId);
    }

    public static boolean discard(MinecraftServer server, StructureRef reference) {
        return STRUCTURES.world().discard(server, reference);
    }
}
