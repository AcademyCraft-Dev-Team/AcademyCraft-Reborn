package org.academy.internal.client.renderer;

import software.bernie.geckolib.animatable.GeoAnimatable;
import software.bernie.geckolib.model.DefaultedBlockGeoModel;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;
import software.bernie.geckolib.model.DefaultedItemGeoModel;
import net.minecraft.resources.ResourceLocation;
import org.academy.AcademyCraft;

public final class RelayPlatformGeo {

    public static final ResourceLocation TEXTURE = AcademyCraft.academy("textures/block/relay_satellite.png");

    private RelayPlatformGeo() {
    }

    public static <T extends GeoAnimatable> DefaultedBlockGeoModel<T> blockModel(ResourceLocation modelId) {
        return new DefaultedBlockGeoModel<>(modelId) {
            @Override
            public ResourceLocation getTextureResource(T entity) {
                return TEXTURE;
            }
        };
    }

    public static <T extends GeoAnimatable> DefaultedEntityGeoModel<T> entityModel(ResourceLocation modelId) {
        return new DefaultedEntityGeoModel<>(modelId) {
            @Override
            public ResourceLocation getTextureResource(T entity) {
                return TEXTURE;
            }
        };
    }

    public static <T extends GeoAnimatable> DefaultedItemGeoModel<T> itemModel(ResourceLocation modelId) {
        return new DefaultedItemGeoModel<>(modelId) {
            @Override
            public ResourceLocation getTextureResource(T entity) {
                return TEXTURE;
            }
        };
    }
}
