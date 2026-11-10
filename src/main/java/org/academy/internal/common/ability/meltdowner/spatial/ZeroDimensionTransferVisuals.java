package org.academy.internal.common.ability.meltdowner.spatial;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.vfx.SkillVfxState;
import org.academy.api.server.ability.spatial.EntitySpatialTransfers;
import org.academy.api.server.ability.spatial.SpatialTransferOperations;
import org.academy.internal.server.vfx.SkillVfxRuntime;

/** Reuses the Meltdowner white-core green cut beam at the two authoritative endpoints. */
final class ZeroDimensionTransferVisuals {
    private ZeroDimensionTransferVisuals() {}

    static void emit(ServerPlayer player, SpatialTransferOperations.Handle handle) {
        var preview = handle.preview();
        if (preview == null || handle.status() != SpatialTransferOperations.Status.CHARGING
                && handle.status() != SpatialTransferOperations.Status.TRANSFERRED) return;
        endpoint(player, preview.source());
        endpoint(player, preview.destination());
    }

    private static void endpoint(ServerPlayer player, EntitySpatialTransfers.Address address) {
        var level = player.level().getServer().getLevel(address.dimension());
        if (level == null) return;
        var center = address.position().add(0, .9, 0);
        SkillVfxRuntime.emit(level, new SkillVfxState.DimensionCut(center, center.add(0, 0, -1), new Vec3(1, 0, 0), 18));
    }
}
