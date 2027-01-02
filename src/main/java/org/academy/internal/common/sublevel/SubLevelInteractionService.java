package org.academy.internal.common.sublevel;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

import static org.academy.api.server.ability.WorldBlockTargets.hasChunkAt;

public final class SubLevelInteractionService {
    private SubLevelInteractionService() {
    }

    private static @Nullable SubLevelRuntime interactionRuntime(MinecraftServer server, SubLevelId id, @Nullable ServerPlayer player) {
        return SubLevelServer.runtime(server, id)
                .filter(runtime -> player == null || player.level() == runtime.host())
                .filter(runtime -> runtime.get(id).filter(SubLevelServer::published).isPresent())
                .orElse(null);
    }

    public static boolean breakBlock(MinecraftServer server, SubLevelId id, BlockPos local,
                                     @Nullable ServerPlayer player) {
        var runtime = interactionRuntime(server, id, player);
        if (runtime == null) return false;
        var subLevel = runtime.get(id).orElse(null);
        if (subLevel == null) return false;
        var level = runtime.storage().level();
        var world = runtime.storage().worldPosition(subLevel.plot(), local);
        if (!hasChunkAt(level, world) || level.getBlockState(world).isAir()) return false;
        if (player != null && !level.mayInteract(player, world)) return false;
        if (!level.destroyBlock(world, player != null, player)) return false;
        runtime.refreshGeometry(id);
        return true;
    }
}
