package org.academy.mixin.client;

import org.academy.internal.client.ability.mentalout.WideAreaInterferenceClientState;
import com.mojang.blaze3d.vertex.QuadInstance;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import org.academy.internal.client.render.erosion.ErosionRegion;
import org.academy.internal.client.render.erosion.TerrainLighting;
import org.academy.internal.client.structure.StructureTerrainOcclusion;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ModelBlockRenderer.class)
public abstract class MixinModelBlockRenderer {
    @Shadow
    @Final
    private boolean ambientOcclusion;
    @Shadow
    @Final
    private QuadInstance quadInstance;
    @Unique
    private @Nullable TerrainLighting academy$voxelLighting;

    @Inject(method = "tesselateBlock", at = @At("HEAD"), cancellable = true)
    private void academy$prepareErosion(BlockQuadOutput output, float x, float y, float z, BlockAndTintGetter level,
                                        BlockPos pos, BlockState state, BlockStateModel model, long seed, CallbackInfo ci) {
        if (WideAreaInterferenceClientState.isBlockHidden(pos)) {
            academy$voxelLighting = null;
            ci.cancel();
            return;
        }
        academy$voxelLighting = TerrainLighting.prepare(level, pos, state, ambientOcclusion);
    }

    @Inject(method = "putQuadWithTint", at = @At("HEAD"))
    private void academy$lightErosion(BlockQuadOutput output, float x, float y, float z, BlockAndTintGetter level,
                                      BlockState state, BlockPos pos, BakedQuad quad, CallbackInfo ci) {
        if (academy$voxelLighting != null) academy$voxelLighting.apply(quad, quadInstance);
    }

    @Inject(method = "tesselateBlock", at = @At("RETURN"))
    private void academy$releaseErosion(CallbackInfo ci) {
        academy$voxelLighting = null;
    }

    @ModifyArg(method = "tesselateAmbientOcclusion", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/block/BlockModelLighter;prepareQuadAmbientOcclusion(Lnet/minecraft/client/renderer/block/BlockAndTintGetter;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/client/resources/model/geometry/BakedQuad;Lcom/mojang/blaze3d/vertex/QuadInstance;)V"), index = 0)
    private BlockAndTintGetter academy$sampleStructures(BlockAndTintGetter level) {
        return level instanceof StructureTerrainOcclusion.Region region ? region.academy$ambientOcclusionView() : level;
    }

    @Inject(method = "shouldRenderFace(Lnet/minecraft/client/renderer/block/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;Lnet/minecraft/core/BlockPos;)Z", at = @At("HEAD"), cancellable = true)
    private void academy$faceThroughBore(BlockAndTintGetter level, BlockPos ignoredPos, BlockState ignoredState, Direction ignoredDirection,
                                         BlockPos neighbor, CallbackInfoReturnable<Boolean> result) {
        if (WideAreaInterferenceClientState.isBlockHidden(neighbor)
                || ErosionRegion.cell(level, neighbor, level.getBlockState(neighbor)) != null)
            result.setReturnValue(true);
    }
}
