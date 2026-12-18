package org.academy.api.server.ability.electromaster;

import org.academy.AcademyMagneticTransfer;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.function.BooleanSupplier;

public final class MagneticTransfer {
    private MagneticTransfer() {}

    public record Plan(boolean magnetic, BooleanSupplier move) {}

    public static Plan plan(ServerPlayer player, BlockPos pos, int hotbarSlot, boolean collect) {
        return AcademyMagneticTransfer.plan(player, pos, hotbarSlot, collect);
    }

    public static Plan plan(ServerLevel level, ServerPlayer player, BlockPos pos, int hotbarSlot, boolean collect) {
        return AcademyMagneticTransfer.plan(level, player, pos, hotbarSlot, collect);
    }
}
