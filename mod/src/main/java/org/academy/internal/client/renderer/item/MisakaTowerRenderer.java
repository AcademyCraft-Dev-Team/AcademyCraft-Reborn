package org.academy.internal.client.renderer.item;

import software.bernie.geckolib.animatable.GeoAnimatable;
import software.bernie.geckolib.model.DefaultedItemGeoModel;
import software.bernie.geckolib.renderer.GeoItemRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import software.bernie.geckolib.cache.object.GeoBone;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import org.academy.AcademyCraft;
import org.jspecify.annotations.Nullable;

public final class MisakaTowerRenderer<T extends Item & GeoAnimatable> extends GeoItemRenderer<T> {
    public MisakaTowerRenderer() {
        super(new DefaultedItemGeoModel<>(AcademyCraft.academy("misaka_tower")));
        useAlternateGuiLighting();
        addRenderLayer(new OutlineBoneGeoLayer<>(this));
    }

    @Override
    public void renderCubesOfBone(PoseStack pose, GeoBone bone, VertexConsumer vertices, int light, int overlay, int color) {
        if (OutlineBoneGeoLayer.isOutline(bone)) return;
        super.renderCubesOfBone(pose, bone, vertices, light, overlay, color);
    }

    @Override
    public RenderType getRenderType(T item, ResourceLocation texture, @Nullable MultiBufferSource buffers, float tick) {
        return MisakaTowerRenderTypes.body(texture);
    }
}
