package org.academy.internal.common.ability.electromaster.program;

import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.api.common.ability.program.ProgramStructureAnchor;
import org.academy.api.common.ability.program.ProgramStructureControl;
import org.academy.api.common.ability.program.ProgramStructureOperationResult;
import org.academy.api.common.ability.program.ProgramStructurePose;
import org.academy.api.common.ability.program.ProgramStructureReference;
import org.academy.api.common.ability.program.ProgramTargetResolver;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.internal.common.ability.program.ProgramActionTransaction;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

public interface ElectromasterProgramRuntime extends ProgramTargetResolver,
        org.academy.api.common.ability.program.ProgramStructureOrientationRuntime,
        org.academy.api.common.ability.program.ProgramStructureGroupRuntime,
        org.academy.api.common.ability.program.ProgramStructureControlRuntime {
    Object caster();

    Optional<Object> lookTarget();

    ProgramActionTransaction.ProgramAction arcDischarge(
            Object entity,
            float power
    );

    default ProgramActionTransaction.ProgramAction arcDischargeFrom(Object origin, Object entity, float power) {
        return arcDischarge(entity, power);
    }

    default ProgramActionTransaction.ProgramAction magneticTransfer(ProgramBlockPosition position, int slot,
                                                                    boolean collect, boolean forceMagnetize) {
        throw new UnsupportedOperationException("Magnetic transfer is unavailable");
    }

    default ProgramActionTransaction.ProgramAction pushVelocity(
            Object entity, ProgramDirection direction, double speed, boolean forceMagnetize) {
        throw new UnsupportedOperationException("Magnetic impulses are unavailable in this runtime");
    }

    ProgramActionTransaction.ProgramAction magneticMove(
            Object target,
            ProgramWorldPosition destination,
            float power,
            ElectromasterProgramNodeCatalog.EnergyTargetType targetType,
            ElectromasterProgramNodeCatalog.MagneticMode mode,
            boolean forceMagnetize
    );

    List<ProgramBlockPosition> chargeableBlocksAround(
            ProgramWorldPosition center,
            double radius
    );

    List<?> magneticEntitiesAround(ProgramWorldPosition center, double radius);

    OptionalDouble entityEnergyFraction(Object entity);

    OptionalDouble blockEnergyFraction(ProgramBlockPosition block);

    int redstonePower(ProgramBlockPosition block);

    ProgramActionTransaction.ProgramAction currentRecharge(
            Object target,
            ElectromasterProgramNodeCatalog.EnergyTargetType targetType
    );

    StructureOperation extractStructure(ProgramBlockPosition host, int budget, boolean forceMagnetize);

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
            float power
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
    default ProgramActionTransaction.ProgramAction rechargeBlocks(java.util.List<ProgramBlockPosition> blocks,
                                                                  boolean redstone, int parameter) {
        throw new UnsupportedOperationException("Batch recharge is unavailable");
    }

    default ProgramActionTransaction.ProgramAction rechargeProjectedBlocks(
            java.util.List<org.academy.internal.common.ability.program.ProgramProjection> blocks,
            boolean redstone, int parameter) {
        throw new UnsupportedOperationException("Projected recharge is unavailable");
    }
}
