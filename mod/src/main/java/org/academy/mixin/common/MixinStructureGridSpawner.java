package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.StructureGridSpawner;
import net.minecraft.world.phys.AABB;
import org.academy.api.common.gametest.GameTestData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(StructureGridSpawner.class)
public abstract class MixinStructureGridSpawner {
    @ModifyExpressionValue(method = "spawnStructure", at = @At(value = "NEW", target = "net/minecraft/core/BlockPos"))
    private BlockPos academy$structureCorner(BlockPos corner, GameTestInfo test) {
        int padding = GameTestData.padding(test);
        return corner.offset(padding, padding, padding);
    }

    @ModifyExpressionValue(method = "spawnStructure", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/gametest/framework/StructureUtils;getStructureBounds(Lnet/minecraft/world/level/block/entity/StructureBlockEntity;)Lnet/minecraft/world/phys/AABB;"))
    private AABB academy$testBounds(AABB structureBounds, GameTestInfo test) {
        return structureBounds.inflate(GameTestData.padding(test));
    }
}
