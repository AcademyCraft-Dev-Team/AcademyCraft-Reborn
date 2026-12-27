package org.academy.internal.client.renderer.item;

import software.bernie.geckolib.animatable.GeoAnimatable;
import software.bernie.geckolib.model.DefaultedBlockGeoModel;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoItemRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import org.academy.internal.client.renderer.RelayPlatformGeo;

public final class GeoBlockItemRenderer<T extends Item & GeoAnimatable> extends GeoItemRenderer<T> {
    public GeoBlockItemRenderer(ResourceLocation modelId) {
        this(modelId, 1.0F, false);
    }

    public GeoBlockItemRenderer(ResourceLocation modelId, float scale) {
        this(modelId, scale, false);
    }

    public GeoBlockItemRenderer(ResourceLocation modelId, float scale, boolean sharedRelayPlatformTexture) {
        super(sharedRelayPlatformTexture
                ? RelayPlatformGeo.blockModel(modelId)
                : new DefaultedBlockGeoModel<>(modelId));
        useAlternateGuiLighting();
        if (scale != 1.0F) {
            withScale(scale);
        }
    }

    public GeoBlockItemRenderer(GeoModel<T> model, float scale) {
        super(model);
        useAlternateGuiLighting();
        if (scale != 1.0F) {
            withScale(scale);
        }
    }
}
