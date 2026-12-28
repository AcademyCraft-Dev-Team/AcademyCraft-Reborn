package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.academy.api.common.gametest.GameTestData;
import org.misaka.MisakaNetwork;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(GameTestInfo.class)
public abstract class MixinGameTestInfo {
    @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/gametest/framework/StructureUtils;getStructureBoundingBox(Lnet/minecraft/world/level/block/entity/StructureBlockEntity;)Lnet/minecraft/world/level/levelgen/structure/BoundingBox;"))
    private BoundingBox academy$ensureTestChunks(BoundingBox structureBounds) {
        var test = GameTestInfo.class.cast(this);
        if (!(test.getTestFunction().function() instanceof GameTestData.Instance)
                && !test.getStructureName().startsWith(MisakaNetwork.MOD_ID + ":")) return structureBounds;

        var level = test.getLevel();
        var bounds = structureBounds.inflatedBy(GameTestData.padding(test));
        bounds.intersectingChunks().forEach(chunk -> {
            if (!level.getForcedChunks().contains(chunk.toLong())) level.setChunkForced(chunk.x, chunk.z, true);
        });
        return bounds;
    }

    @ModifyExpressionValue(method = {"startExecution", "tickInternal"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;getGameTime()J"))
    private long academy$testClock(long gameTime) {
        var test = GameTestInfo.class.cast(this);
        return test.getTestName().startsWith("academy:") ? test.getLevel().getServer().getTickCount() : gameTime;
    }
}
