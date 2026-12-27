package org.academy.internal.client.renderer.item;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import software.bernie.geckolib.animatable.GeoAnimatable;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.renderer.GeoRenderer;
import software.bernie.geckolib.renderer.layer.GeoRenderLayer;

public final class OutlineBoneGeoLayer<T extends GeoAnimatable> extends GeoRenderLayer<T> {
    public OutlineBoneGeoLayer(GeoRenderer<T> renderer) {
        super(renderer);
    }

    static boolean isOutline(GeoBone bone) {
        return bone.getName().endsWith("_outline");
    }

    @Override
    public void renderForBone(PoseStack pose, T item, GeoBone bone, RenderType type, MultiBufferSource buffers,
                              VertexConsumer vertexConsumer, float partialTick, int light, int overlay) {
        if (!isOutline(bone)) return;
        var vertices = buffers.getBuffer(MisakaTowerRenderTypes.outline(getTextureResource(item)));
        for (var cube : bone.getCubes()) {
            pose.pushPose();
            getRenderer().renderCube(pose, cube, vertices, LightTexture.FULL_BRIGHT, overlay, -1);
            pose.popPose();
        }
    }
}
