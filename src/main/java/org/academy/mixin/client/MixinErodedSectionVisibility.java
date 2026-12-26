package org.academy.mixin.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.chunk.VisGraph;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.BitSet;

@Mixin(VisGraph.class)
abstract class MixinErodedSectionVisibility {
    @Unique private boolean academy$checkedSection;
    @Unique private @Nullable BitSet academy$openCells;

    @Inject(method = "setOpaque", at = @At("HEAD"), cancellable = true)
    private void academy$keepBoresVisible(BlockPos pos, CallbackInfo ci) {
        // Each visibility graph belongs to one section build. Snapshot its holes once.
        if (!academy$checkedSection) {
            academy$checkedSection = true;
            var level = Minecraft.getInstance().level;
            if (level == null) return;
            var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            var data = chunk == null ? null : chunk.getExistingDataOrNull(AttachmentTypes.ERODED_CELLS.get());
            if (data == null) return;
            for (long packed : data.cells().keySet()) {
                if (BlockPos.getY(packed) >> 4 != pos.getY() >> 4) continue;
                if (academy$openCells == null) academy$openCells = new BitSet(4096);
                academy$openCells.set(SectionPos.sectionRelativePos(BlockPos.of(packed)));
            }
        }
        if (academy$openCells != null && academy$openCells.get(SectionPos.sectionRelativePos(pos))) ci.cancel();
    }
}
