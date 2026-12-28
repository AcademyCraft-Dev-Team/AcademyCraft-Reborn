package org.academy.internal.common.ability.meltdowner.program;

import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.api.common.ability.program.ProgramTargetResolver;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.api.server.ability.spatial.SpatialTransferOperations;
import org.academy.internal.common.ability.program.ProgramActionTransaction;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * Restricted server-owned environment exposed to Meltdowner programs.
 */
public interface MeltdownerProgramRuntime extends ProgramTargetResolver {
    default ProgramActionTransaction.ProgramAction destroyProjectile(Object projectile) {
        throw new UnsupportedOperationException("Projectile destruction is unavailable");
    }
    default SpatialTransferOperations.Handle prepareTransfer(
            boolean blocks, ProgramWorldPosition source, ProgramWorldPosition destination, @Nullable Object entity,
            @Nullable ProgramWorldPosition secondCorner,
            MeltdownerProgramNodeCatalog.TransferConfiguration configuration, BooleanSupplier active) {
        throw new UnsupportedOperationException("Spatial transfer is unavailable in this runtime");
    }

    @NonNull Object caster();

    @NonNull Optional<Object> lookTarget();

    default Optional<ProgramWorldPosition> spatialAddress(MeltdownerProgramNodeCatalog.AddressSource source, int index) {
        return Optional.empty();
    }

    ProgramActionTransaction.ProgramAction dimensionCut(ProgramDirection direction, @Nullable ProgramDirection planeNormal);

    default ProgramActionTransaction.ProgramAction dimensionCut(ProgramDirection direction,
            @Nullable ProgramDirection planeNormal, float power) {
        return dimensionCut(direction, planeNormal);
    }

    ProgramActionTransaction.ProgramAction fireElectronBeam(
            @Nullable ProgramWorldPosition origin,
            @Nullable ProgramDirection direction,
            @Nullable ProgramWorldPosition target,
            float power,
            boolean destroyBlocks,
            boolean destroyProjectiles
    );

    ProgramActionTransaction.ProgramAction fireMiningBeam(
            @Nullable ProgramWorldPosition origin,
            @Nullable ProgramDirection direction,
            @Nullable ProgramWorldPosition target,
            @Nullable ProgramBlockPosition legacyBlock,
            float power
    );

    ProgramActionTransaction.ProgramAction atomicJet(
            Object entity,
            ProgramDirection direction,
            float power,
            boolean destroyBlocks
    );
}
