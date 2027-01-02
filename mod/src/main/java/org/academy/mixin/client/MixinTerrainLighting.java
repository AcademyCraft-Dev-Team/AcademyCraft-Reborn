package org.academy.mixin.client;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.academy.internal.client.render.erosion.TerrainLighting;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

@Mixin(ModelBlockRenderer.class)
public abstract class MixinTerrainLighting {
    @ModifyArgs(method = "putQuadData", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/VertexConsumer;putBulkData(Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lnet/minecraft/client/renderer/block/model/BakedQuad;[FFFFF[IIZ)V"))
    private void academy$applyLighting(Args args, @Local(argsOnly = true) BlockAndTintGetter level,
                                       @Local(argsOnly = true) BlockState state, @Local(argsOnly = true) BlockPos pos) {
        var lighting = TerrainLighting.prepare(level, pos, state, Minecraft.useAmbientOcclusion());
        if (lighting != null) lighting.apply(args.<BakedQuad>get(1), args.<float[]>get(2), args.<int[]>get(7));
    }
}
