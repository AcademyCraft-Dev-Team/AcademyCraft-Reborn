package org.academy.mixin.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import org.academy.internal.client.render.erosion.ErosionRegion;
import org.academy.internal.client.structure.StructureTerrainOcclusion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(RenderChunkRegion.class)
public abstract class MixinRenderSectionRegion implements StructureTerrainOcclusion.Region, ErosionRegion.View, ErosionRegion.Capture {
    @Unique
    private BlockAndTintGetter academy$lighting = (BlockAndTintGetter) (Object) this;
    @Unique
    private ErosionRegion academy$erosion = ErosionRegion.EMPTY;

    @Override
    public void academy$capture(ClientLevel level, long section) {
        academy$erosion = ErosionRegion.capture(level, section);
        academy$lighting = StructureTerrainOcclusion.capture(level, section, (RenderChunkRegion) (Object) this);
    }

    @Override
    public ErosionRegion academy$erosion() {
        return academy$erosion;
    }

    @Override
    public BlockAndTintGetter academy$ambientOcclusionView() {
        return academy$lighting;
    }
}
