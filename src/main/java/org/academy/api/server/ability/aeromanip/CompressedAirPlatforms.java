package org.academy.api.server.ability.aeromanip;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.internal.common.ability.aeromanip.skills.lv1.LaminarBuffer;

/** Places the temporary foothold formed by Laminar Buffer. */
public final class CompressedAirPlatforms {
    public static final int PLACE_RANGE = 24;

    private CompressedAirPlatforms() {}

    public static boolean place(ServerPlayer caster, BlockPos position) {
        return LaminarBuffer.Server.tryPlacePlatform(caster, position);
    }

    public static boolean placePrecision(ServerPlayer caster, ProgramBlockPosition position) {
        return LaminarBuffer.Server.tryPlacePrecisionPlatform(caster, position);
    }
}
