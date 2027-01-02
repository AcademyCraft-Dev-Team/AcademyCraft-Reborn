package org.academy.mixin.client;

import net.minecraft.world.level.BlockAndTintGetter;
import org.academy.internal.client.structure.StructureTerrainOcclusion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(targets = "net.minecraft.client.renderer.block.ModelBlockRenderer$AmbientOcclusionFace")
public abstract class MixinTerrainOcclusion {
    @ModifyVariable(method = "calculate", at = @At("HEAD"), argsOnly = true)
    private BlockAndTintGetter academy$ambientOcclusionView(BlockAndTintGetter level) {
        return level instanceof StructureTerrainOcclusion.Region region ? region.academy$ambientOcclusionView() : level;
    }
}
