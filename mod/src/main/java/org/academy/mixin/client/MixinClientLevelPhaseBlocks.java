package org.academy.mixin.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.academy.api.client.render.post.WorldSurfaceMasks;
import org.academy.internal.client.renderer.blockentity.PhasedIronRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
public abstract class MixinClientLevelPhaseBlocks {
    @Inject(method = "setBlocksDirty", at = @At("TAIL"))
    private void academy$updatePhaseBlocks(BlockPos pos, BlockState before, BlockState after, CallbackInfo ignoredCi) {
        PhasedIronRenderer.blockChanged(ClientLevel.class.cast(this), pos, before, after);
        WorldSurfaceMasks.blockChanged(pos);
    }
}
