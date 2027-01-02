package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import org.academy.internal.client.render.erosion.ErosionRegion;
import org.academy.internal.client.render.erosion.TerrainLighting;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.frapi.render.AbstractBlockRenderContext", remap = false)
public abstract class MixinSodiumBlockRenderContext {
    @Shadow
    protected BlockAndTintGetter level;
    @Shadow
    protected BlockPos pos;
    @Shadow
    protected BlockState state;
    @Shadow
    protected boolean useAmbientOcclusion;
    @Unique
    private @Nullable TerrainLighting academy$lighting;
    @Unique
    private @Nullable BakedQuad academy$quad;

    @Inject(method = "isFaceCulled", at = @At("HEAD"), cancellable = true)
    private void academy$throughBore(Direction direction, CallbackInfoReturnable<Boolean> result) {
        if (!(level instanceof ErosionRegion.View view) || !view.academy$erosion().near(pos)) return;
        var neighbor = pos.relative(direction);
        if (ErosionRegion.cell(level, neighbor, level.getBlockState(neighbor)) != null) result.setReturnValue(false);
    }

    @Inject(method = "bufferDefaultModel", at = @At("HEAD"))
    private void academy$prepareErosion(CallbackInfo ci) {
        academy$lighting = TerrainLighting.prepare(level, pos, state, useAmbientOcclusion);
    }

    @Inject(method = "bufferDefaultModel", at = @At(value = "INVOKE", target = "Lnet/caffeinemc/mods/sodium/client/render/frapi/mesh/MutableQuadViewImpl;fromVanilla(Lnet/minecraft/client/renderer/block/model/BakedQuad;Lnet/fabricmc/fabric/api/renderer/v1/material/RenderMaterial;Lnet/minecraft/core/Direction;)Lnet/caffeinemc/mods/sodium/client/render/frapi/mesh/MutableQuadViewImpl;"))
    private void academy$emitQuad(CallbackInfo ci, @Local BakedQuad quad) {
        if (academy$lighting != null) academy$quad = quad;
    }

    @Inject(method = "bufferDefaultModel", at = @At("RETURN"))
    private void academy$releaseErosion(CallbackInfo ci) {
        academy$quad = null;
        academy$lighting = null;
    }

    @WrapOperation(method = "shadeQuad", at = @At(value = "INVOKE",
            target = "Lnet/caffeinemc/mods/sodium/client/model/light/LightPipeline;calculate(Lnet/caffeinemc/mods/sodium/client/model/quad/ModelQuadView;Lnet/minecraft/core/BlockPos;Lnet/caffeinemc/mods/sodium/client/model/light/data/QuadLightData;Lnet/minecraft/core/Direction;Lnet/minecraft/core/Direction;ZZ)V"))
    private void academy$lightErosion(@Coerce Object pipeline, @Coerce Object quad, BlockPos block,
                                      @Coerce Object data, @Nullable Direction cull, Direction face,
                                      boolean shade, boolean enhanced, Operation<Void> calculate) {
        calculate.call(pipeline, quad, block, data, cull, face, shade, enhanced);
        if (academy$quad != null && academy$lighting != null) {
            academy$lighting.apply(academy$quad, (TerrainLighting.SodiumOutput) data);
        }
    }
}
