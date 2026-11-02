package org.academy.mixin.common;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(ChunkMap.class)
public interface MisakaChunkMapAccess {
    @Accessor("entityMap")
    Int2ObjectMap<?> academy$getTrackedEntities();

    @Invoker("getPlayerViewDistance")
    int academy$getPlayerViewDistance(ServerPlayer player);

    @Invoker("isChunkTracked")
    boolean academy$isChunkTracked(ServerPlayer player, int chunkX, int chunkZ);
}
