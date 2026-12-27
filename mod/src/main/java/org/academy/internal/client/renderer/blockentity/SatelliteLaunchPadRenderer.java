package org.academy.internal.client.renderer.blockentity;

import net.minecraft.client.renderer.MultiBufferSource;
import software.bernie.geckolib.renderer.GeoBlockRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.academy.api.client.render.state.SubmitNodeCollector;
import org.academy.internal.client.render.overlay.WorldLineOverlayPass;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.client.render.Render;
import org.academy.internal.client.renderer.RelayPlatformGeo;
import org.academy.internal.common.world.level.block.entity.SatelliteLaunchPadBlockEntity;
import org.joml.Matrix4f;
import org.jspecify.annotations.Nullable;

public final class SatelliteLaunchPadRenderer
        extends GeoBlockRenderer<SatelliteLaunchPadBlockEntity> {
    private static final float WATER_MAX_HEIGHT = 8.0f / 9.0f;
    private static final float WATER_INSET = 0.02f;
    private static final int WATER_ALPHA = 160;

    private final GeoBlockRenderer<SatelliteLaunchPadBlockEntity> satelliteRenderer;

    public SatelliteLaunchPadRenderer(BlockEntityRendererProvider.Context context) {
        super(RelayPlatformGeo.blockModel(AcademyCraft.academy("satellite_launch_pad")));
        this.satelliteRenderer = new GeoBlockRenderer<>(RelayPlatformGeo.blockModel(AcademyCraft.academy("relay_satellite")));
    }

    @Override
    public void render(SatelliteLaunchPadBlockEntity blockEntity, float partialTick, PoseStack poseStack,
                       MultiBufferSource buffers, int light, int overlay) {
        super.render(blockEntity, partialTick, poseStack, buffers, light, overlay);
        float fill = blockEntity.getWaterMb() / (float) SatelliteLaunchPadBlockEntity.WATER_CAPACITY_MB;
        var level = blockEntity.getLevel();
        int color = level == null ? 0x3F76E4 : level.getBiome(blockEntity.getBlockPos()).value().getWaterColor();
        submitWater(Mth.clamp(fill, 0F, 1F), color, poseStack, new SubmitNodeCollector(buffers));
        if (blockEntity.hasSeatedSatellite()) {
            satelliteRenderer.render(blockEntity, partialTick, poseStack, buffers, light, overlay);
        }
    }

    private static void submitWater(float fill, int argb, PoseStack poseStack, SubmitNodeCollector renderTasks) {
        if (fill <= 0.001f) {
            return;
        }
        float height = fill * WATER_MAX_HEIGHT;
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        float x0 = WATER_INSET;
        float x1 = 1.0f - WATER_INSET;
        float z0 = WATER_INSET;
        float z1 = 1.0f - WATER_INSET;
        float y0 = 0.01f;
        float y1 = height;

        var effects = WorldLineOverlayPass.blockEffects(renderTasks);
        effects.submitCustomGeometry(poseStack, Render.RenderTypes.POS_COLOR_QUADS_NO_DEPTH_WRITE, (pose, consumer) -> {
            Matrix4f matrix = pose.pose();
            quad(consumer, matrix, r, g, b, x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1);
            quad(consumer, matrix, r, g, b, x0, y0, z1, x1, y0, z1, x1, y0, z0, x0, y0, z0);
            quad(consumer, matrix, r, g, b, x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0);
            quad(consumer, matrix, r, g, b, x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0);
            quad(consumer, matrix, r, g, b, x1, y0, z1, x0, y0, z1, x0, y1, z1, x1, y1, z1);
            quad(consumer, matrix, r, g, b, x0, y0, z1, x0, y0, z0, x0, y1, z0, x0, y1, z1);
        });
    }

    private static void quad(
            VertexConsumer consumer,
            Matrix4f matrix,
            int r,
            int g,
            int b,
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3
    ) {
        vertex(consumer, matrix, x0, y0, z0, r, g, b);
        vertex(consumer, matrix, x1, y1, z1, r, g, b);
        vertex(consumer, matrix, x2, y2, z2, r, g, b);
        vertex(consumer, matrix, x3, y3, z3, r, g, b);
    }

    private static void vertex(
            VertexConsumer consumer,
            Matrix4f matrix,
            float x,
            float y,
            float z,
            int r,
            int g,
            int b
    ) {
        consumer.addVertex(matrix, x, y, z).setColor(r, g, b, WATER_ALPHA);
    }

    @Override
    public AABB getRenderBoundingBox(SatelliteLaunchPadBlockEntity blockEntity) {
        return blockEntity.getRenderBoundingBox();
    }

}
