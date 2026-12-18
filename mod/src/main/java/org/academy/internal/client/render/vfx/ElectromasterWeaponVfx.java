package org.academy.internal.client.render.vfx;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.academy.internal.client.animation.SweepAnimationTimeline;
import org.jspecify.annotations.Nullable;



public final class ElectromasterWeaponVfx {
    public static final int SWEEP_DURATION_TICKS = 10;
    static final SweepAnimationTimeline<SweepMarker> IRON_SAND_SWEEPS =
            new SweepAnimationTimeline<>();
    private static @Nullable ClientLevel animationLevel;

    private ElectromasterWeaponVfx() {
    }

    public static void enqueueIronSandSweep(int entityId) {
        var minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.level.getEntity(entityId) == null) return;
        if (animationLevel != minecraft.level) {
            clearSweeps();
            animationLevel = minecraft.level;
        }
        IRON_SAND_SWEEPS.enqueue(
                entityId,
                minecraft.level.getGameTime(),
                SweepMarker.INSTANCE
        );
    }

    public static void clientTick() {
        var minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            clearSweeps();
            return;
        }
        if (animationLevel != minecraft.level) {
            clearSweeps();
            animationLevel = minecraft.level;
            return;
        }
        IRON_SAND_SWEEPS.prune(
                minecraft.level.getGameTime(),
                SWEEP_DURATION_TICKS,
                entityId -> minecraft.level.getEntity(entityId) != null
        );
    }

    public static void clearSweeps() {
        IRON_SAND_SWEEPS.clear();
        animationLevel = null;
    }

    enum SweepMarker {
        INSTANCE
    }
}
