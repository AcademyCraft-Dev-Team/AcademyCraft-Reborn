package org.academy.internal.client.structure;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.academy.api.common.structure.StructurePose;
import org.academy.internal.client.sublevel.SubLevelClientInteraction;
import org.academy.internal.common.structure.space.NativeStructureView;
import org.joml.Quaternionf;
import org.jspecify.annotations.Nullable;

@EventBusSubscriber(Dist.CLIENT)
public final class StructureSelectionOutline {
    private StructureSelectionOutline() {
    }

    private record Target(NativeStructureView view, BlockPos local, StructurePose pose) {
    }

    private static @Nullable Target pick(Minecraft minecraft) {
        var input = StructureInput.capture(minecraft);
        if (input == null || minecraft.getCameraEntity() != input.player() || input.player().isSpectator()) return null;
        var hit = SubLevelClientInteraction.hit(input);
        if (hit != null) return new Target(hit.view(), hit.localPosition(), hit.pose());
        var player = input.player();
        var partial = minecraft.getTimer().getGameTimeDeltaPartialTick(false);
        var other = NativeStructureRaycast.pick(player, player.blockInteractionRange(), partial).orElse(null);
        return other == null ? null : new Target(other.projection().view(), other.localPosition(), other.pose());
    }

    @SubscribeEvent
    public static void suppressTerrain(RenderHighlightEvent.Block event) {
        if (pick(Minecraft.getInstance()) != null) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRIPWIRE_BLOCKS) return;
        var minecraft = Minecraft.getInstance();
        if (minecraft.options.hideGui) return;
        var target = pick(minecraft);
        if (target == null) return;
        var view = target.view();
        var local = target.local();
        var pose = target.pose();
        var shape = view.getBlockState(local).getShape(view, local, CollisionContext.of(minecraft.player));
        var origin = pose.localToWorldPoint(Vec3.atLowerCornerOf(local)).subtract(event.getCamera().getPosition());
        var stack = event.getPoseStack();
        stack.pushPose();
        try {
            stack.translate(origin.x, origin.y, origin.z);
            stack.mulPose(new Quaternionf(pose.rotation()));
            var buffers = minecraft.renderBuffers().bufferSource();
            var lines = RenderType.lines();
            var out = buffers.getBuffer(lines);
            var transform = stack.last();
            shape.forAllEdges((x, y, z, endX, endY, endZ) -> {
                var n = new Vec3(endX - x, endY - y, endZ - z).normalize();
                out.addVertex(transform, (float) x, (float) y, (float) z).setColor(0, 0, 0, 102)
                        .setNormal(transform, (float) n.x, (float) n.y, (float) n.z);
                out.addVertex(transform, (float) endX, (float) endY, (float) endZ).setColor(0, 0, 0, 102)
                        .setNormal(transform, (float) n.x, (float) n.y, (float) n.z);
            });
            buffers.endBatch(lines);
        } finally {
            stack.popPose();
        }
    }
}
