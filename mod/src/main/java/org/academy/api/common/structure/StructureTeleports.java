package org.academy.api.common.structure;

import static org.academy.AcademyCraft.STRUCTURES;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.UUID;

public final class StructureTeleports {
    private StructureTeleports() {}

    public record Request(StructureRef reference, UUID runtimeId, Vec3 destinationCenter,
                          @Nullable StructurePose rotation) {
        public Request {
            Objects.requireNonNull(reference, "reference");
            Objects.requireNonNull(runtimeId, "runtimeId");
            StructurePose.requireFinite(destinationCenter, "destinationCenter");
        }
    }

    public enum Result { TELEPORTED, READY, UNAVAILABLE, OCCUPIED, DENIED, BLOCKED, BUDGET_EXCEEDED }

    public static Result check(ServerLevel host, Entity actor, Request request) {
        return STRUCTURES.world().check(host, actor, request);
    }

    public static Result teleport(ServerLevel host, Entity actor, Request request) {
        return STRUCTURES.world().teleport(host, actor, request);
    }

    public static Result teleportBatch(ServerLevel host, Entity actor, java.util.List<Request> requests) {
        return STRUCTURES.world().teleportBatch(host, actor, requests);
    }
}
