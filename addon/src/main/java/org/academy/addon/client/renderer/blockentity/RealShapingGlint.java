package org.academy.addon.client.renderer.blockentity;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.BlockModelRenderState;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.util.context.ContextKey;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ExtractLevelRenderStateEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import org.academy.AcademyCraft;
import org.academy.addon.registry.AddonAttachmentTypes;

import java.util.ArrayList;
import java.util.List;

@EventBusSubscriber(Dist.CLIENT)
public final class RealShapingGlint {
    private static final ContextKey<List<Overlay>> OVERLAYS = new ContextKey<>(AcademyCraft.academy("real_shape_glint"));

    @SubscribeEvent
    public static void extract(ExtractLevelRenderStateEvent event) {
        var level = event.getLevel();
        var camera = event.getRenderState().cameraRenderState;
        var overlays = new ArrayList<Overlay>();
        var models = Minecraft.getInstance().getModelManager().getBlockStateModelSet();
        var random = RandomSource.create();
        for (int x = -4; x <= 4; x++)
            for (int z = -4; z <= 4; z++) {
                var chunk = level.getChunkSource().getChunkNow((camera.blockPos.getX() >> 4) + x, (camera.blockPos.getZ() >> 4) + z);
                if (chunk == null || !chunk.hasData(AddonAttachmentTypes.REAL_SHAPES)) continue;
                chunk.getData(AddonAttachmentTypes.REAL_SHAPES).forEach((key, origin) -> {
                    if (!origin.profile().behavior().glint()) return;
                    var pos = BlockPos.of(key);
                    var bounds = new AABB(pos);
                    if (!pos.closerToCenterThan(camera.pos, 64) || !event.getFrustum().isVisible(bounds)) return;
                    var state = chunk.getBlockState(pos);
                    var parts = new ArrayList<BlockStateModelPart>();
                    random.setSeed(state.getSeed(pos));
                    models.get(state).collectParts(level, pos, state, random, parts);
                    if (!parts.isEmpty()) overlays.add(new Overlay(bounds, parts));
                    else {
                        var cube = Blocks.STONE.defaultBlockState();
                        models.get(cube).collectParts(level, pos, cube, random, parts);
                        for (var box : state.getShape(level, pos).toAabbs())
                            overlays.add(new Overlay(box.move(pos), parts));
                    }
                });
            }
        event.getRenderState().setRenderData(OVERLAYS, overlays);
    }

    @SubscribeEvent
    public static void submit(SubmitCustomGeometryEvent event) {
        var state = event.getLevelRenderState();
        var overlays = state.getRenderData(OVERLAYS);
        if (overlays == null || overlays.isEmpty()) return;
        var camera = state.cameraRenderState.pos;
        var poses = event.getPoseStack();
        var collector = event.getSubmitNodeCollector().order(1);
        for (var overlay : overlays) {
            var bounds = overlay.bounds();
            poses.pushPose();
            poses.translate(bounds.minX - camera.x, bounds.minY - camera.y, bounds.minZ - camera.z);
            poses.scale((float) bounds.getXsize(), (float) bounds.getYsize(), (float) bounds.getZsize());
            collector.submitBlockModel(poses, DarkmatterBlockRenderer.SHIMMER, overlay.model(),
                    BlockModelRenderState.EMPTY_TINTS, 0xf000f0, OverlayTexture.NO_OVERLAY, 0);
            poses.popPose();
        }
    }

    private record Overlay(AABB bounds, List<BlockStateModelPart> model) {
    }
}
