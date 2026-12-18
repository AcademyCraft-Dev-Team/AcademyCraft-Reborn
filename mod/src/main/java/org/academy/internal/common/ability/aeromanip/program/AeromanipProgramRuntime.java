package org.academy.internal.common.ability.aeromanip.program;

import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.internal.common.ability.program.ProgramPowerScale;
import org.academy.api.common.ability.program.ProgramStructureAnchor;
import org.academy.api.common.ability.program.ProgramStructureControl;
import org.academy.api.common.ability.program.ProgramStructureOperationResult;
import org.academy.api.common.ability.program.ProgramStructurePose;
import org.academy.api.common.ability.program.ProgramStructureReference;
import org.academy.api.common.ability.program.ProgramTargetResolver;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.internal.common.ability.aeromanip.charge.AeromanipChargeTier;
import org.academy.internal.common.ability.program.ProgramActionTransaction;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.Optional;

public interface AeromanipProgramRuntime extends ProgramTargetResolver,
        org.academy.api.common.ability.program.ProgramStructureOrientationRuntime,
        org.academy.api.common.ability.program.ProgramStructureGroupRuntime,
        org.academy.api.common.ability.program.ProgramStructureControlRuntime {
    Object caster();

    Optional<Object> lookTarget();

    ProgramActionTransaction.ProgramAction airflowPush(
            Object entity,
            ProgramDirection direction,
            float power
    );

    default ProgramActionTransaction.ProgramAction pushVelocity(Object entity, ProgramDirection direction, double speed) {
        return pushVelocity(entity, direction, speed, ProgramPowerScale.DEFAULT);
    }

    default ProgramActionTransaction.ProgramAction pushVelocity(
            Object entity, ProgramDirection direction, double speed, float power) {
        throw new UnsupportedOperationException("Factor airflow push is unavailable");
    }

    ProgramActionTransaction.ProgramAction laminarCut(
            @Nullable ProgramWorldPosition origin,
            ProgramDirection direction,
            float power,
            AeromanipChargeTier chargeTier,
            float chargeCostMultiplier,
            @Nullable ProgramDirection planeDirection,
            AeromanipProgramNodeCatalog.BladePlaneMode planeMode
    );

    ProgramActionTransaction.ProgramAction placeTemporaryJetNozzle(
            Object target,
            ProgramDirection direction,
            AeromanipProgramNodeCatalog.NozzleTargetType targetType
    );

    default ProgramActionTransaction.ProgramAction vortexPull(ProgramWorldPosition position) {
        throw new UnsupportedOperationException("Vortex pull is unavailable");
    }

    default ProgramActionTransaction.ProgramAction adiabaticCompression(ProgramWorldPosition position, int ticks) {
        throw new UnsupportedOperationException("Adiabatic compression is unavailable");
    }

    ProgramActionTransaction.ProgramAction fireJets(int durationSeconds);

    int ownedJetNozzleCount(
            ProgramWorldPosition center,
            double radius,
            @Nullable ProgramDirection direction
    );

    ProgramActionTransaction.ProgramAction launchBlockStructure(
            ProgramBlockPosition seed,
            ProgramDirection direction,
            AeromanipProgramNodeCatalog.BlockStructureLaunchConfiguration configuration
    );

    StructureOperation extractStructure(ProgramBlockPosition host, int radius, int budget);

    StructureOperation controlStructure(ProgramStructureReference structure);

    StructureOperation moveStructure(
            ProgramStructureControl control,
            @Nullable ProgramWorldPosition target,
            @Nullable ProgramStructureAnchor anchor,
            double seconds
    );

    StructureOperation rotateStructure(
            ProgramStructureControl control,
            @Nullable ProgramStructurePose pose
    );

    @Override
    default Operation rotateOrientation(ProgramStructureControl control, @Nullable ProgramStructurePose pose) {
        return Operation.fromLegacy(rotateStructure(control, pose).result());
    }

    StructureOperation launchStructure(
            ProgramStructureControl control,
            ProgramDirection direction,
            float power,
            double seconds
    );

    StructureOperation releaseStructure(ProgramStructureControl control);

    StructureOperation staticizeStructure(
            ProgramStructureReference structure,
            @Nullable ProgramBlockPosition target
    );

    record StructureOperation(
            @Nullable ProgramStructureReference structure,
            @Nullable ProgramStructureControl control,
            ProgramStructureOperationResult result
    ) {
        public StructureOperation {
            Objects.requireNonNull(result, "result");
        }

        public static StructureOperation result(ProgramStructureOperationResult result) {
            return new StructureOperation(null, null, result);
        }

        public static StructureOperation structure(
                ProgramStructureReference structure,
                ProgramStructureOperationResult result
        ) {
            return new StructureOperation(Objects.requireNonNull(structure, "structure"), null, result);
        }

        public static StructureOperation control(
                ProgramStructureControl control,
                ProgramStructureOperationResult result
        ) {
            return new StructureOperation(null, Objects.requireNonNull(control, "control"), result);
        }

        public static StructureOperation rejected(String detail) {
            return result(ProgramStructureOperationResult.rejected(detail));
        }

        public static StructureOperation unavailable(String detail) {
            return result(ProgramStructureOperationResult.unavailable(detail));
        }
    }
}
