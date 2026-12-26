package org.academy.api.common.structure;

import net.minecraft.core.BlockPos;
import org.jspecify.annotations.Nullable;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public final class StructureStaticization {
    private StructureStaticization() {
    }

    public record LocalCell(BlockPos localPosition, boolean blockEntityData) {
        public LocalCell {
            localPosition = Objects.requireNonNull(localPosition, "localPosition").immutable();
        }
    }

    public interface World {
        boolean isInWorldBounds(BlockPos position);

        boolean isLoaded(BlockPos position);

        boolean isOccupied(BlockPos position);

        boolean canPlace(BlockPos position, LocalCell cell, int quarterTurns);
    }

    @FunctionalInterface
    public interface Permission {
        boolean allows(BlockPos position);
    }

    public enum Status {
        READY,
        INVALID_STRUCTURE,
        CONTENT_UNAVAILABLE,
        DUPLICATE_TARGET,
        OUT_OF_WORLD,
        UNLOADED,
        PERMISSION_DENIED,
        OCCUPIED,
        ROTATION_UNSUPPORTED,
        NOT_PLACEABLE
    }

    public record Plan(Status status, @Nullable BlockPos problemPosition, int placements) {
        public Plan {
            Objects.requireNonNull(status, "status");
            problemPosition = problemPosition == null ? null : problemPosition.immutable();
            placements = Math.max(0, placements);
        }

        public boolean ready() {
            return status == Status.READY;
        }

        public String detail() {
            return status.name().toLowerCase(Locale.ROOT);
        }
    }

    public static Plan plan(
            @Nullable BlockPos anchor,
            int quarterTurns,
            boolean poseAligned,
            List<LocalCell> cells,
            World world,
            Permission permission
    ) {
        Objects.requireNonNull(cells, "cells");
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(permission, "permission");
        if (anchor == null || cells.isEmpty()) {
            return new Plan(Status.INVALID_STRUCTURE, null, 0);
        }
        if (!poseAligned) return new Plan(Status.ROTATION_UNSUPPORTED, anchor, 0);
        var targets = new HashSet<BlockPos>();
        for (var cell : cells) {
            var target = targetOf(anchor, cell.localPosition(), quarterTurns);
            if (cell.blockEntityData() && quarterTurns % 4 != 0) {
                return new Plan(Status.ROTATION_UNSUPPORTED, target, 0);
            }
            if (!targets.add(target)) {
                return new Plan(Status.DUPLICATE_TARGET, target, 0);
            }
            if (!world.isInWorldBounds(target)) {
                return new Plan(Status.OUT_OF_WORLD, target, 0);
            }
            if (!world.isLoaded(target)) {
                return new Plan(Status.UNLOADED, target, 0);
            }
            if (!permission.allows(target)) {
                return new Plan(Status.PERMISSION_DENIED, target, 0);
            }
            if (world.isOccupied(target)) {
                return new Plan(Status.OCCUPIED, target, 0);
            }
            if (!world.canPlace(target, cell, quarterTurns)) {
                return new Plan(quarterTurns % 4 == 0
                        ? Status.NOT_PLACEABLE : Status.ROTATION_UNSUPPORTED, target, 0);
            }
        }
        return new Plan(Status.READY, null, cells.size());
    }

    public static BlockPos targetOf(BlockPos anchor, BlockPos localPosition, int quarterTurns) {
        Objects.requireNonNull(anchor, "anchor");
        Objects.requireNonNull(localPosition, "localPosition");
        return anchor.offset(BlockStructureGridAlignment.rotateOffset(
                localPosition, quarterTurns));
    }
}
