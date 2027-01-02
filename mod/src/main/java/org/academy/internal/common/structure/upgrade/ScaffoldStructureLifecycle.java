package org.academy.internal.common.structure.upgrade;

import net.minecraft.server.level.ServerLevel;
import org.academy.api.common.structure.upgrade.StructureGridRestoration;
import org.academy.api.common.structure.upgrade.StructureOperation;
import org.academy.api.common.structure.upgrade.StructureProvenance;

import java.util.Objects;
import java.util.UUID;

public final class ScaffoldStructureLifecycle implements StructureProvenance, StructureGridRestoration {
    @Override
    public StructureOperation.Result<Metadata> query(StructureOperation.Context context) {
        Objects.requireNonNull(context, "context");

        return StructureOperation.unsupported("provenance_query_unimplemented");
    }

    @Override
    public StructureOperation.Result<Preparation> prepare(StructureOperation.Context context, Metadata metadata) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(metadata, "metadata");

        return StructureOperation.unsupported("provenance_prepare_unimplemented");
    }

    @Override
    public StructureOperation.Result<Preview> preview(Access access, Options options) {
        Objects.requireNonNull(access, "access");
        Objects.requireNonNull(options, "options");

        return StructureOperation.unsupported("restoration_preview_unimplemented");
    }

    @Override
    public StructureOperation.Result<Progress> request(Access access, Request request) {
        Objects.requireNonNull(access, "access");
        Objects.requireNonNull(request, "request");

        return StructureOperation.unsupported("restoration_request_unimplemented");
    }

    @Override
    public StructureOperation.Result<Progress> status(ServerLevel host, RestorationActor actor, UUID operationId) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(operationId, "operationId");

        return StructureOperation.unsupported("restoration_status_unimplemented");
    }

    @Override
    public StructureOperation.Result<Progress> cancel(Access access, UUID operationId) {
        Objects.requireNonNull(access, "access");
        Objects.requireNonNull(operationId, "operationId");

        return StructureOperation.unsupported("restoration_cancel_unimplemented");
    }

    @Override
    public StructureOperation.Result<Hold> hold(StructureOperation.Context context, HoldRequest request) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(request, "request");

        return StructureOperation.unsupported("restoration_hold_unimplemented");
    }

    @Override
    public StructureOperation.Result<Hold> renewHold(StructureOperation.Context context, UUID holdId,
                                                     HoldRequest request) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(holdId, "holdId");
        Objects.requireNonNull(request, "request");

        return StructureOperation.unsupported("restoration_hold_renew_unimplemented");
    }

    @Override
    public StructureOperation.Result<Void> releaseHold(StructureOperation.Context context, UUID holdId) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(holdId, "holdId");

        return StructureOperation.unsupported("restoration_hold_release_unimplemented");
    }
}
