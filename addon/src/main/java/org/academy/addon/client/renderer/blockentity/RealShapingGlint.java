package org.academy.addon.client.renderer.blockentity;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.academy.addon.registry.AddonAttachmentTypes;

@EventBusSubscriber(Dist.CLIENT)
public final class RealShapingGlint {
    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) return;
        var minecraft = Minecraft.getInstance();
        var level = minecraft.level;
        if (level == null) return;
        var camera = event.getCamera().getPosition();
        var center = event.getCamera().getBlockPosition();
        var models = minecraft.getBlockRenderer();
        var buffers = minecraft.renderBuffers().bufferSource();
        var poses = event.getPoseStack();
        for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) {
            var chunk = level.getChunkSource().getChunkNow((center.getX() >> 4) + x, (center.getZ() >> 4) + z);
            if (chunk == null || !chunk.hasData(AddonAttachmentTypes.REAL_SHAPES)) continue;
            chunk.getData(AddonAttachmentTypes.REAL_SHAPES).forEach((key, origin) -> {
                if (!origin.profile().behavior().glint()) return;
                var pos = BlockPos.of(key);
                if (!pos.closerToCenterThan(camera, 64) || !event.getFrustum().isVisible(new AABB(pos))) return;
                var state = chunk.getBlockState(pos);
                poses.pushPose();
                poses.translate(pos.getX() - camera.x, pos.getY() - camera.y, pos.getZ() - camera.z);
                if (!DarkmatterBlockRenderer.renderShimmer(models, poses, buffers, state, state.getSeed(pos))) {
                    for (var box : state.getShape(level, pos).toAabbs()) {
                        poses.pushPose();
                        poses.translate(box.minX, box.minY, box.minZ);
                        poses.scale((float) box.getXsize(), (float) box.getYsize(), (float) box.getZsize());
                        DarkmatterBlockRenderer.renderShimmer(models, poses, buffers, Blocks.STONE.defaultBlockState(), 42L);
                        poses.popPose();
                    }
                }
                poses.popPose();
            });
        }
        buffers.endBatch(DarkmatterBlockRenderer.SHIMMER);
    }
}
