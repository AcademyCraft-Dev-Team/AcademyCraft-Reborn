package org.academy.internal.common.ability.electromaster.arc;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.common.ability.electromaster.skystrike.SkyStrikeProfile;
import org.academy.internal.common.ability.electromaster.skystrike.SkyStrikeVisualPacket;
import org.academy.internal.server.ability.ElectromasterGraphEffects;

public final class ElectromasterArcEffects {
    private ElectromasterArcEffects() {
    }

    public static void spawnChainArc(ServerLevel level, Vec3 start, Vec3 end) {
        ElectromasterGraphEffects.spawnChainArc(level, start, end);
    }

    public static void spawnShieldInterceptRing(ServerLevel level, Vec3 center, Vec3 direction) {
        ElectromasterGraphEffects.spawnShieldInterceptRing(level, center, direction);
    }

    public static void spawnSkyStrike(ServerLevel level, Vec3 impact) {
        spawnSkyStrike(level, impact, SkyStrikeProfile.LIGHTNING_STORM);
    }

    public static void spawnSkyStrike(ServerLevel level, Vec3 impact, SkyStrikeProfile profile) {
        SkyStrikeVisualPacket.broadcast(level, impact, profile);
    }
}
