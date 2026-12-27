package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import org.academy.api.common.gametest.GameTestData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(GameTestHelper.class)
public abstract class MixinGameTestHelper {
    @ModifyExpressionValue(method = {"absolutePos", "absoluteVec", "relativePos", "relativeVec"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/gametest/framework/GameTestInfo;getStructureBlockPos()Lnet/minecraft/core/BlockPos;"))
    private BlockPos academy$structureOrigin(BlockPos structureBlock) {
        var test = ((GameTestHelper) (Object) this).testInfo;
        return test.getTestFunction().function() instanceof GameTestData.Instance ? structureBlock.above() : structureBlock;
    }
}
