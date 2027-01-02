package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.academy.internal.server.world.imaginarydistrict.ImaginaryDistrictVisibility;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Map;

@Mixin(ClientboundLevelChunkPacketData.class)
abstract class MixinImaginaryDistrictChunkPacket {
    @WrapOperation(method = {"calculateChunkSize", "extractChunkData"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/LevelChunk;getSections()[Lnet/minecraft/world/level/chunk/LevelChunkSection;"))
    private static LevelChunkSection[] academy$sections(LevelChunk chunk, Operation<LevelChunkSection[]> original) {
        return ImaginaryDistrictVisibility.sections(chunk, original.call(chunk));
    }

    @WrapOperation(method = "<init>(Lnet/minecraft/world/level/chunk/LevelChunk;)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/LevelChunk;getBlockEntities()Ljava/util/Map;"))
    private Map<BlockPos, BlockEntity> academy$blockEntities(LevelChunk chunk,
                                                             Operation<Map<BlockPos, BlockEntity>> original) {
        return ImaginaryDistrictVisibility.blockEntities(chunk, original.call(chunk));
    }
}
