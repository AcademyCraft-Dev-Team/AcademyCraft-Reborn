package org.academy.internal.client.structure;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.BlockOutlineRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.util.ARGB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.academy.api.common.structure.StructurePose;
import org.academy.internal.client.sublevel.SubLevelClientInteraction;
import org.academy.internal.common.structure.space.NativeStructureView;
import org.joml.Quaternionf;
import org.jspecify.annotations.Nullable;

import java.util.List;

public final class StructureSelectionOutline {
    private StructureSelectionOutline() {
    }

    public static @Nullable BlockOutlineRenderState extract(Minecraft minecraft) {
        var input = StructureInput.capture(minecraft);
        if (input == null || minecraft.getCameraEntity() != input.player() || input.player().isSpectator()) return null;
        var hit = SubLevelClientInteraction.hit(input);
        if (hit != null) return outline(minecraft, hit.view(), hit.localPosition(), hit.pose());
        var player = input.player();
        var partial = minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        var other = NativeStructureRaycast.pick(player, player.blockInteractionRange(), partial).orElse(null);
        return other == null ? null : outline(minecraft, other.projection().view(), other.localPosition(), other.pose());
    }

    private static BlockOutlineRenderState outline(Minecraft minecraft, NativeStructureView view, BlockPos local,
                                                   StructurePose pose) {
        var shape = view.getBlockState(local).getShape(view, local, CollisionContext.of(minecraft.player));
        var origin = pose.localToWorldPoint(Vec3.atLowerCornerOf(local));
        boolean contrast = minecraft.options.highContrastBlockOutline().get();
        boolean improved = minecraft.gameRenderer.useImprovedTransparency();
        float width = minecraft.gameRenderer.gameRenderState().windowRenderState.appropriateLineWidth;
        return new BlockOutlineRenderState(BlockPos.containing(origin), false, contrast, shape, List.of(
                (state, collector, stack, level) -> {
                    stack.pushPose();
                    stack.translate(origin.subtract(level.cameraRenderState.pos));
                    stack.rotate(new Quaternionf(pose.rotation()));
                    if (contrast) collector.submitShapeOutline(stack, shape, RenderTypes.secondaryBlockOutline(),
                            -16777216, 7.0F, false);
                    var lines = contrast ? RenderTypes.linesDepthBias() : improved
                            ? RenderTypes.linesTranslucentNoDepthWrite() : RenderTypes.linesTranslucent();
                    collector.submitShapeOutline(stack, shape, lines, contrast ? -11010079 : ARGB.black(102), width, false);
                    stack.popPose();
                    return true;
                }));
    }
}
