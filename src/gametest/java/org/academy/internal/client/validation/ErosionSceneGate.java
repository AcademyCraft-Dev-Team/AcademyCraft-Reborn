package org.academy.internal.client.validation;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.concurrent.TimeUnit;

/** Counts only consecutive, visible in-world time. Owned by the client thread. */
final class ErosionSceneGate {
    private long stableSince;
    private int stableTicks;

    boolean ready(Minecraft mc, BlockPos target, boolean received) {
        if (!received || !mc.isGameLoadFinished() || mc.player == null || mc.level == null
                || mc.gui.screen() != null || mc.gui.overlay() != null || !mc.level.hasChunkAt(target)
                || !mc.levelRenderer.isSectionCompiledAndVisible(target)) {
            stableTicks = 0;
            return false;
        }
        long now = System.nanoTime();
        if (stableTicks++ == 0) stableSince = now;
        return stableTicks >= 100 && now - stableSince >= TimeUnit.SECONDS.toNanos(5);
    }
}
