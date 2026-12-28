package org.academy.internal.common.world.item;

import com.geckolib.animatable.GeoItem;
import com.geckolib.animatable.client.GeoRenderProvider;
import com.geckolib.animatable.instance.AnimatableInstanceCache;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.renderer.GeoItemRenderer;
import com.geckolib.util.GeckoLibUtil;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;
import org.academy.internal.client.renderer.item.RelaySatelliteItemRenderer;
import org.jspecify.annotations.Nullable;

import java.util.function.Consumer;

/** Hyperdimensional Misaka relay satellite; target dimension is stored on the stack. */
public final class HyperNetworkRelaySatelliteItem extends Item implements GeoItem {
    public static final Identifier DEFAULT_TARGET = Identifier.withDefaultNamespace("the_nether");
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    public HyperNetworkRelaySatelliteItem(Properties properties) {
        super(properties.stacksTo(16)
                .component(ItemDataComponents.RELAY_TARGET_DIMENSION.get(), DEFAULT_TARGET));
    }

    public static ResourceKey<Level> targetDimension(ItemStack stack) {
        Identifier id = stack.getOrDefault(
                ItemDataComponents.RELAY_TARGET_DIMENSION.get(),
                DEFAULT_TARGET
        );
        if (id == null) {
            id = DEFAULT_TARGET;
        }
        var key = ResourceKey.create(Registries.DIMENSION, id);
        if (Level.OVERWORLD.equals(key)) {
            return Level.NETHER;
        }
        return key;
    }

    public static void setTargetDimension(@Nullable ItemStack stack, @Nullable ResourceKey<Level> dimension) {
        if (stack == null || dimension == null || Level.OVERWORLD.equals(dimension)) {
            return;
        }
        stack.set(ItemDataComponents.RELAY_TARGET_DIMENSION.get(), dimension.identifier());
    }

    @Override
    public void appendHoverText(
            ItemStack stack,
            TooltipContext context,
            TooltipDisplay display,
            Consumer<Component> tooltipAdder,
            TooltipFlag flag
    ) {
        var path = targetDimension(stack).identifier().getPath();
        var dimKey = switch (path) {
            case "the_nether" -> "gui.academy.aerospace_signal_cabin.ops_dim_full_nether";
            case "the_end" -> "gui.academy.aerospace_signal_cabin.ops_dim_full_end";
            default -> null;
        };
        if (dimKey != null) {
            tooltipAdder.accept(Component.translatable(
                    "item.academy.hyper_network_relay_satellite.target",
                    Component.translatable(dimKey)
            ));
        } else {
            tooltipAdder.accept(Component.translatable(
                    "item.academy.hyper_network_relay_satellite.target",
                    Component.literal(targetDimension(stack).identifier().toString())
            ));
        }
    }

    @Override
    public void createGeoRenderer(Consumer<GeoRenderProvider> consumer) {
        consumer.accept(new GeoRenderProvider() {
            private @Nullable GeoItemRenderer<?> renderer;

            @Override
            public GeoItemRenderer<?> getGeoItemRenderer() {
                if (this.renderer == null) {
                    this.renderer = new RelaySatelliteItemRenderer<>();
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
