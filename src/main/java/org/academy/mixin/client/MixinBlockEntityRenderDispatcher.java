package org.academy.mixin.client;

import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.academy.internal.client.ability.mentalout.WideAreaInterferenceClientState;
import org.academy.internal.client.time.TemporalBlockEntityPresentation;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockEntityRenderDispatcher.class)
public abstract class MixinBlockEntityRenderDispatcher {
    @ModifyVariable(
            method = "tryExtractRenderState(Lnet/minecraft/world/level/block/entity/BlockEntity;FLnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;ZLnet/minecraft/client/renderer/culling/Frustum;)Lnet/minecraft/client/renderer/blockentity/state/BlockEntityRenderState;",
            at = @At("HEAD"), argsOnly = true)
    private float academy$sampleTemporalBlock(float partialTick, BlockEntity block) {
        return TemporalBlockEntityPresentation.phase(block, partialTick);
    }

    @Inject(method = "tryExtractRenderState", at = @At("HEAD"), cancellable = true)
    private <E extends BlockEntity, S extends BlockEntityRenderState> void academy$hideWideAreaBlockEntity(
            E blockEntity,
            float ignoredPartialTick,
            ModelFeatureRenderer.CrumblingOverlay ignoredCrumblingOverlay,
            boolean ignoredForce,
            CallbackInfoReturnable<@Nullable S> cir
    ) {
        if (WideAreaInterferenceClientState.isBlockHidden(blockEntity.getBlockPos())) {
            cir.setReturnValue(null);
        }
    }
}
