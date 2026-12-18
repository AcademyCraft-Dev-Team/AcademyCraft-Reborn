package org.academy.internal.common.ability.accelerator.program;

import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramStructureAnchor;
import org.academy.api.common.ability.program.ProgramStructureControl;
import org.academy.api.common.ability.program.ProgramStructureOperationResult;
import org.academy.api.common.ability.program.ProgramStructurePose;
import org.academy.api.common.ability.program.ProgramStructureReference;
import org.academy.api.common.ability.program.ProgramTargetResolver;
import org.academy.api.common.ability.program.ProgramVector;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.internal.common.ability.program.ProgramActionTransaction;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

public interface AcceleratorProgramRuntime extends ProgramTargetResolver,
        org.academy.api.common.ability.program.ProgramStructureOrientationRuntime,
        org.academy.api.common.ability.program.ProgramStructureGroupRuntime,
        org.academy.api.common.ability.program.ProgramStructureControlRuntime {
    Object caster();

    Optional<Object> lookTarget();

    List<?> incomingProjectiles();

    default ProgramActionTransaction.ProgramAction separateEntity(Object entity) {
        throw new UnsupportedOperationException("Entity separation is unavailable in this runtime");
    }

    default ProgramActionTransaction.ProgramAction wingSweep() {
        throw new UnsupportedOperationException("White-wing sweep is unavailable in this runtime");
    }

    default ProgramActionTransaction.ProgramAction wingSweep(float power) {
        return wingSweep();
    }

    default ProgramActionTransaction.ProgramAction wingDash() {
        throw new UnsupportedOperationException("White-wing dash is unavailable in this runtime");
    }

    default ProgramActionTransaction.ProgramAction wingDash(float power) {
        return wingDash();
    }

    default ProgramActionTransaction.ProgramAction guardEntities(org.academy.api.common.ability.program.ProgramFactor.Collection targets) {
        throw new UnsupportedOperationException("White-wing guard is unavailable in this runtime");
    }

    ProgramActionTransaction.ProgramAction applyVector(
            Object entity,
            ProgramDirection direction,
            AcceleratorProgramStrength strength
    );

    default ProgramActionTransaction.ProgramAction pushVelocity(Object entity, ProgramDirection direction, double speed) {
        throw new UnsupportedOperationException("Entity impulses are unavailable in this runtime");
    }

    default ProgramActionTransaction.ProgramAction pushStructure(
            ProgramStructureReference structure, ProgramDirection direction, double speed) {
        throw new UnsupportedOperationException("Structure impulses are unavailable in this runtime");
    }

    ProgramActionTransaction.ProgramAction rewriteMotion(
            Object entity,
            ProgramVector motion,
            float power
    );

    ProgramActionTransaction.ProgramAction kineticImpact(
            Object entity,
            ProgramDirection direction,
            AcceleratorProgramStrength strength
    );

    ProgramActionTransaction.ProgramAction kineticShockwave(
            ProgramWorldPosition position,
            ProgramDirection direction,
            float power,
            boolean destroyBlocks,
            int radius
    );

    ProgramActionTransaction.ProgramAction redirectProjectile(
            Object projectile,
            ProgramDirection direction
    );

    ProgramActionTransaction.ProgramAction displaceTarget(
            ProgramFactor target,
            ProgramDirection direction,
            AcceleratorProgramStrength strength
    );

    StructureOperation extractStructure(ProgramBlockPosition host, int tier, int budget);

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
            AcceleratorProgramStrength strength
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
