package org.academy.internal.common.ability.teleport.program;

import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.api.common.ability.program.ProgramVector;
import org.academy.api.common.ability.program.ProgramTargetResolver;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.internal.common.ability.program.ProgramActionTransaction;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Optional;

/**
 * Restricted server-owned environment exposed to Teleport programs.
 */
public interface TeleportProgramRuntime extends ProgramTargetResolver {
    @NonNull Object caster();

    @NonNull Optional<Object> lookTarget();

    ProgramActionTransaction.ProgramAction teleportSelf(
            ProgramWorldPosition destination,
            float power
    );

    ProgramActionTransaction.ProgramAction teleportEntity(
            Object target,
            Object destination,
            @Nullable ProgramDirection direction,
            float power,
            TeleportProgramNodeCatalog.TargetType targetType
    );

    boolean isSpaceSafe(Object entity, ProgramWorldPosition position);

    default ProgramActionTransaction.ProgramAction spatialImpact(Object target, float power, boolean damage, int durationTicks) {
        throw new UnsupportedOperationException("Spatial impact is unavailable");
    }

    default ProgramActionTransaction.ProgramAction teleportRelative(
            Object target, ProgramVector offset, int dimensions, TeleportProgramNodeCatalog.TargetType type) {
        throw new UnsupportedOperationException("Relative teleport is unavailable");
    }

    default ProgramActionTransaction.ProgramAction teleportRelative(
            Object target, ProgramVector offset, int dimensions, TeleportProgramNodeCatalog.TargetType type,
            TeleportProgramNodeCatalog.RelativeMode mode) {
        if (mode == TeleportProgramNodeCatalog.RelativeMode.CASTER) return teleportRelative(target, offset, dimensions, type);
        throw new UnsupportedOperationException("Target-relative teleport is unavailable");
    }

    /** Successful block/item transfers are final. Implementations restore their own partial failures. */
    default ProgramActionTransaction.ProgramAction teleportBlockOrItem(
            ProgramBlockPosition position,
            int hotbarSlot,
            TeleportProgramNodeCatalog.BlockItemTeleportMode mode
    ) {
        throw new UnsupportedOperationException("Block-item teleport is unavailable");
    }

    default ProgramActionTransaction.ProgramAction teleportBlockOrItem(ProgramBlockPosition position, int hotbarSlot,
            TeleportProgramNodeCatalog.BlockItemTeleportMode mode, boolean damage) {
        return teleportBlockOrItem(position, hotbarSlot, mode);
    }

    default ProgramActionTransaction.ProgramAction teleportBlockOrItem(ProgramBlockPosition position, int hotbarSlot,
            TeleportProgramNodeCatalog.BlockItemTeleportMode mode, boolean damage, float power) {
        return teleportBlockOrItem(position, hotbarSlot, mode, damage);
    }

    default ProgramActionTransaction.ProgramAction teleportBlockOrItem(ProgramBlockPosition position, int hotbarSlot,
            TeleportProgramNodeCatalog.BlockItemTeleportMode mode, boolean damage, float power,
            @Nullable ProgramDirection direction) {
        return teleportBlockOrItem(position, hotbarSlot, mode, damage, power);
    }
}
