package org.academy.mixin.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.core.SectionPos;
import org.academy.internal.client.render.erosion.ErosionRegion;
import org.academy.internal.client.structure.StructureTerrainOcclusion;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderSectionRegion.class)
public abstract class MixinRenderSectionRegion implements StructureTerrainOcclusion.Region, ErosionRegion.View {
    @Shadow
    @Final
    private ClientLevel level;
    @Shadow
    @Final
    private int minSectionX;
    @Shadow
    @Final
    private int minSectionY;
    @Shadow
    @Final
    private int minSectionZ;
    @Unique
    private BlockAndTintGetter academy$lighting;
    @Unique
    private ErosionRegion academy$erosion = ErosionRegion.EMPTY;

    @Inject(method = "<init>(Lnet/minecraft/client/multiplayer/ClientLevel;III[Lnet/minecraft/client/renderer/chunk/SectionCopy;Lit/unimi/dsi/fastutil/longs/Long2ObjectFunction;)V",
            at = @At("RETURN"))
    private void academy$captureStructureOcclusion(CallbackInfo ci) {
        long section = SectionPos.asLong(minSectionX + 1, minSectionY + 1, minSectionZ + 1);
        academy$erosion = ErosionRegion.capture(level, section);
        academy$lighting = StructureTerrainOcclusion.capture(level, section, (RenderSectionRegion) (Object) this);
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
