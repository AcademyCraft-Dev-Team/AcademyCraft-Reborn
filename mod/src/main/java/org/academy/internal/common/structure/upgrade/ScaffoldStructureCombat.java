package org.academy.internal.common.structure.upgrade;

import org.academy.api.common.structure.upgrade.StructureDamage;
import org.academy.api.common.structure.upgrade.StructureFracture;
import org.academy.api.common.structure.upgrade.StructureImpactFeed;
import org.academy.api.common.structure.upgrade.StructureOperation;

import java.util.Objects;
import java.util.UUID;

public final class ScaffoldStructureCombat implements StructureDamage, StructureImpactFeed, StructureFracture {
    @Override
    public StructureOperation.Result<StructureDamage.Batch> query(StructureDamage.Authority authority, StructureDamage.Request request) {
        Objects.requireNonNull(authority, "authority");
        Objects.requireNonNull(request, "request");

        return StructureOperation.unsupported("damage_query_scaffold");
    }

    @Override
    public StructureOperation.Result<StructureDamage.Receipt> apply(StructureDamage.Authority authority, StructureDamage.Batch batch) {
        Objects.requireNonNull(authority, "authority");
        Objects.requireNonNull(batch, "batch");

        return StructureOperation.unsupported("damage_apply_scaffold");
    }

    @Override
    public StructureOperation.Result<StructureDamage.Progress> status(StructureDamage.Authority authority, UUID operationId) {
        Objects.requireNonNull(authority, "authority");
        Objects.requireNonNull(operationId, "operationId");

        return StructureOperation.unsupported("damage_status_scaffold");
    }

    @Override
    public StructureOperation.Result<StructureDamage.Progress> cancel(StructureDamage.Authority authority, UUID operationId) {
        Objects.requireNonNull(authority, "authority");
        Objects.requireNonNull(operationId, "operationId");

        return StructureOperation.unsupported("damage_cancel_scaffold");
    }

    @Override
    public StructureOperation.Result<StructureImpactFeed.Batch> drain(StructureImpactFeed.LaunchAccess access, StructureImpactFeed.Cursor cursor) {
        Objects.requireNonNull(access, "access");
        Objects.requireNonNull(cursor, "cursor");

        return StructureOperation.unsupported("impact_feed_scaffold");
    }

    @Override
    public StructureOperation.Result<StructureFracture.Plan> plan(StructureImpactFeed.LaunchAccess access, StructureFracture.Request request) {
        Objects.requireNonNull(access, "access");
        Objects.requireNonNull(request, "request");

        return StructureOperation.unsupported("fracture_plan_scaffold");
    }

    @Override
    public StructureOperation.Result<StructureFracture.Reservation> reserve(StructureImpactFeed.LaunchAccess access, StructureFracture.Plan plan) {
        Objects.requireNonNull(access, "access");
        Objects.requireNonNull(plan, "plan");

        return StructureOperation.unsupported("fracture_reserve_scaffold");
    }

    @Override
    public StructureOperation.Result<StructureFracture.Receipt> commit(StructureImpactFeed.LaunchAccess access, StructureFracture.Reservation reservation) {
        Objects.requireNonNull(access, "access");
        Objects.requireNonNull(reservation, "reservation");

        return StructureOperation.unsupported("fracture_commit_scaffold");
    }

    @Override
    public StructureOperation.Result<StructureFracture.Progress> status(StructureImpactFeed.LaunchAuthority authority, UUID operationId) {
        Objects.requireNonNull(authority, "authority");
        Objects.requireNonNull(operationId, "operationId");

        return StructureOperation.unsupported("fracture_status_scaffold");
    }

    @Override
    public StructureOperation.Result<StructureFracture.Progress> abort(StructureImpactFeed.LaunchAuthority authority, UUID operationId) {
        Objects.requireNonNull(authority, "authority");
        Objects.requireNonNull(operationId, "operationId");

        return StructureOperation.unsupported("fracture_abort_scaffold");
    }
}
