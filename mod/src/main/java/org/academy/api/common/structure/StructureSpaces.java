package org.academy.api.common.structure;

import net.minecraft.server.MinecraftServer;

import java.util.Optional;

import static org.academy.AcademyCraft.STRUCTURES;

public final class StructureSpaces {
    private StructureSpaces() {
    }

    public static StructureBackend backend(MinecraftServer server) {
        return STRUCTURES.world().backend(server);
    }

    public static StructureBackendStatus status(MinecraftServer server) {
        return STRUCTURES.world().status(server);
    }

    public static Optional<StructureHandle> resolve(MinecraftServer server, StructureRef reference) {
        return STRUCTURES.world().resolve(server, reference);
    }

    public static StructurePresentationStatus presentationStatus(MinecraftServer server, StructureRef reference) {
        return STRUCTURES.world().presentationStatus(server, reference);
    }
}
