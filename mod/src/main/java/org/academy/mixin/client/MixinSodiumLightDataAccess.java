package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import org.academy.internal.client.structure.StructureTerrainOcclusion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.model.light.data.LightDataAccess", remap = false)
public abstract class MixinSodiumLightDataAccess {
    @ModifyReceiver(method = "compute", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/block/BlockAndTintGetter;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockAndTintGetter academy$sampleStructures(BlockAndTintGetter level, BlockPos pos) {
        return level instanceof StructureTerrainOcclusion.Region region ? region.academy$ambientOcclusionView() : level;
    }
}
