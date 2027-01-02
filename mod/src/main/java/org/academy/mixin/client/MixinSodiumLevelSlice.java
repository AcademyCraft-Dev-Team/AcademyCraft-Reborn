package org.academy.mixin.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.academy.internal.client.render.erosion.ErosionRegion;
import org.academy.internal.client.structure.StructureTerrainOcclusion;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.world.LevelSlice", remap = false)
public abstract class MixinSodiumLevelSlice implements StructureTerrainOcclusion.Region, ErosionRegion.View {
    @Shadow
    @Final
    private ClientLevel level;
    @Shadow
    private BoundingBox volume;
    @Unique
    private ErosionRegion academy$erosion = ErosionRegion.EMPTY;
    @Unique
    private BlockAndTintGetter academy$lighting = (BlockAndTintGetter) (Object) this;

    @Inject(method = "copyData", at = @At("RETURN"))
    private void academy$captureStructureOcclusion(CallbackInfo ci) {
        academy$erosion = ErosionRegion.capture(level, SectionPos.asLong(volume.getCenter()));
        academy$lighting = StructureTerrainOcclusion.capture(level, SectionPos.asLong(volume.getCenter()),
                (BlockAndTintGetter) (Object) this);
    }

    @Inject(method = "reset", at = @At("HEAD"))
    private void academy$releaseStructureOcclusion(CallbackInfo ci) {
        academy$erosion = ErosionRegion.EMPTY;
        academy$lighting = (BlockAndTintGetter) (Object) this;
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
