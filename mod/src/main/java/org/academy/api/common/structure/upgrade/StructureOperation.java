package org.academy.api.common.structure.upgrade;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.academy.api.common.structure.StructureRef;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public final class StructureOperation {
    private StructureOperation() {
    }

    public static <T> Result<T> unsupported(String detail) {
        return new Result<>(Status.UNSUPPORTED, detail, Optional.empty(), Optional.empty());
    }

    public enum Status {
        READY, RUNNING, COMPLETED, BLOCKED, TERRAIN_PENDING, CONFLICT, UNSUPPORTED, STALE, DENIED
    }

    public record ActorContext(ServerLevel host, Entity actor) {
        public ActorContext {
            Objects.requireNonNull(host, "host");
            Objects.requireNonNull(actor, "actor");
        }
    }

    public record Context(ServerLevel host, StructureRef reference, UUID runtimeId,
                          Entity actor, long expectedContentRevision) {
        public Context {
            Objects.requireNonNull(host, "host");
            Objects.requireNonNull(reference, "reference");
            Objects.requireNonNull(runtimeId, "runtimeId");
            Objects.requireNonNull(actor, "actor");
            if (expectedContentRevision < 0) throw new IllegalArgumentException("Negative revision");
        }
    }

    public record Result<T>(Status status, String detail, Optional<UUID> operationId, Optional<T> value) {
        public Result {
            Objects.requireNonNull(status, "status");
            Objects.requireNonNull(detail, "detail");
            Objects.requireNonNull(operationId, "operationId");
            Objects.requireNonNull(value, "value");
            if (detail.isBlank() || detail.length() > 256) throw new IllegalArgumentException("Invalid detail");
            if (status == Status.RUNNING && operationId.isEmpty()) {
                throw new IllegalArgumentException("Running operation requires an identity");
            }
            if (status == Status.UNSUPPORTED && (operationId.isPresent() || value.isPresent())) {
                throw new IllegalArgumentException("Unsupported operation cannot own work or publish a value");
            }
        }
    }
}
