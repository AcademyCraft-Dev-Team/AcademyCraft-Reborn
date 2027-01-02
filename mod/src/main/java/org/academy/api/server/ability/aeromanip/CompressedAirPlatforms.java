package org.academy.api.server.ability.aeromanip;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import org.academy.AcademyAbilityEffects;
import org.academy.api.common.ability.program.ProgramBlockPosition;

public final class CompressedAirPlatforms {
    public static final int PLACE_RANGE = 24;

    private CompressedAirPlatforms() {
    }

    public static boolean place(ServerPlayer caster, BlockPos position) {
        return AcademyAbilityEffects.place(caster, position);
    }

    public static boolean placePrecision(ServerPlayer caster, ProgramBlockPosition position) {
        return AcademyAbilityEffects.placePrecision(caster, position);
    }
}
