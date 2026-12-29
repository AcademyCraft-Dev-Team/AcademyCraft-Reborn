package org.academy.internal.common.ability.electromaster.arc;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import static org.academy.api.server.ability.WorldBlockTargets.hasChunkAt;

/**
 * Applies vanilla server-side lightning effects without adding a second rendered lightning bolt.
 */
public final class VanillaLightningEffects {
    private VanillaLightningEffects() {
    }

    public static void trigger(ServerLevel level, Vec3 impact, @Nullable ServerPlayer cause) {
        trigger(level, impact, cause, true);
    }

    public static void trigger(@Nullable ServerLevel level, @Nullable Vec3 impact, @Nullable ServerPlayer cause, boolean ignite) {
        if (level == null || impact == null || !isFinite(impact)
                || !hasChunkAt(level, BlockPos.containing(impact))) return;

        var lightning = ignite ? new LightningBolt(EntityTypes.LIGHTNING_BOLT, level) : new ColdBolt(level);
        lightning.setPos(impact.x, impact.y, impact.z);
        lightning.setCause(cause);
        // AcademyCraft applies its own skill-scaled damage after vanilla transformations.
        lightning.setDamage(0.0f);
        try {
            lightning.tick();
        } finally {
            lightning.discard();
        }
    }

    /** Marker for the single vanilla tick; visualOnly would also suppress mob transformations. */
    public static final class ColdBolt extends LightningBolt {
        private ColdBolt(ServerLevel level) {
            super(EntityTypes.LIGHTNING_BOLT, level);
        }
    }

    static boolean isFinite(Vec3 value) {
        return Double.isFinite(value.x) && Double.isFinite(value.y) && Double.isFinite(value.z);
    }
}
