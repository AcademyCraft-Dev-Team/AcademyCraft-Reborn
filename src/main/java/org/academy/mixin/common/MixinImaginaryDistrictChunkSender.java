package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.PlayerChunkSender;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.chunk.LevelChunk;
import org.academy.internal.server.world.imaginarydistrict.ImaginaryDistrictVisibility;
import org.academy.internal.server.ability.DarkmatterBlockViews;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(PlayerChunkSender.class)
abstract class MixinImaginaryDistrictChunkSender {
    @WrapMethod(method = "sendChunk")
    private static void academy$sendChunk(ServerGamePacketListenerImpl connection, ServerLevel level, LevelChunk chunk,
                                          Operation<Void> original) {
        DarkmatterBlockViews.sendChunk(connection.player, () ->
                ImaginaryDistrictVisibility.sendChunk(connection.player, chunk, () -> original.call(connection, level, chunk)));
    }
}
