package org.academy.internal.common.world.item;

import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.client.GeoRenderProvider;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.renderer.GeoItemRenderer;
import software.bernie.geckolib.util.GeckoLibUtil;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;
import org.academy.internal.client.renderer.item.GeoBlockItemRenderer;
import org.jspecify.annotations.Nullable;

import java.util.function.Consumer;

public class GeoBlockItem extends BlockItem implements GeoItem {
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);
    private final ResourceLocation geoModelId;
    private final float renderScale;
    private final boolean sharedRelayPlatformTexture;

    public GeoBlockItem(Block block, Properties properties, ResourceLocation geoModelId) {
        this(block, properties, geoModelId, 1.0F, false);
    }

    public GeoBlockItem(Block block, Properties properties, ResourceLocation geoModelId, float renderScale) {
        this(block, properties, geoModelId, renderScale, false);
    }

    public GeoBlockItem(
            Block block,
            Properties properties,
            ResourceLocation geoModelId,
            float renderScale,
            boolean sharedRelayPlatformTexture
    ) {
        super(block, properties);
        this.geoModelId = geoModelId;
        this.renderScale = renderScale;
        this.sharedRelayPlatformTexture = sharedRelayPlatformTexture;
    }

    @Override
    public void createGeoRenderer(Consumer<GeoRenderProvider> consumer) {
        consumer.accept(new GeoRenderProvider() {
            private @Nullable GeoItemRenderer<?> renderer;

            @Override
            public GeoItemRenderer<?> getGeoItemRenderer() {
                if (this.renderer == null) {
                    this.renderer = new GeoBlockItemRenderer<>(
                            geoModelId, renderScale, sharedRelayPlatformTexture
                    );
                }
                return this.renderer;
            }
        });
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }
}
