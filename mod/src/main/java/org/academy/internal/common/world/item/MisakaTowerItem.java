package org.academy.internal.common.world.item;

import net.minecraft.world.InteractionResultHolder;
import java.util.List;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.client.GeoRenderProvider;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.renderer.GeoItemRenderer;
import software.bernie.geckolib.util.GeckoLibUtil;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.academy.internal.client.renderer.item.MisakaTowerRenderer;
import org.academy.internal.common.network.misaka.MisakaSisterHandInteractPacket;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;

import java.util.function.Consumer;

public final class MisakaTowerItem extends Item implements GeoItem {
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    public MisakaTowerItem(Properties properties) {
        super(properties

                .food(new FoodProperties.Builder().nutrition(8).saturationModifier(0.0375f).alwaysEdible().build()));
    }

    @Override
    public InteractionResult interactLivingEntity(
            ItemStack stack,
            Player player,
            LivingEntity target,
            InteractionHand hand
    ) {
        if (!(target instanceof MisakaSisterEntity sister)) {
            return InteractionResult.PASS;
        }

        if (player.level().isClientSide()) {
            MisakaNetworkClient.send(new MisakaSisterHandInteractPacket(sister.getUUID(), hand));
            return InteractionResult.SUCCESS;
        }
        return sister.forceMobInteract(player, hand);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {

        var aimed = MisakaSisterEntity.findAimedSister(player);
        if (aimed.isPresent()) {
            if (level.isClientSide()) {
                MisakaNetworkClient.send(new MisakaSisterHandInteractPacket(aimed.get().getUUID(), hand));
                return InteractionResultHolder.success(player.getItemInHand(hand));
            }
            return new InteractionResultHolder<>(aimed.get().forceMobInteract(player, hand), player.getItemInHand(hand));
        }
        return super.use(level, player, hand);
    }

    @Override
    public void createGeoRenderer(Consumer<GeoRenderProvider> consumer) {
        consumer.accept(new GeoRenderProvider() {
            private @Nullable GeoItemRenderer<?> renderer;

            @Override
            public GeoItemRenderer<?> getGeoItemRenderer() {
                if (this.renderer == null) {
                    this.renderer = new MisakaTowerRenderer<>();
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

    @Override
    public void appendHoverText(
            ItemStack stack,
            TooltipContext context,
            List<Component> tooltip,
            TooltipFlag flag
    ) {
        tooltip.add(Component.translatable("item.academy.misaka_tower.tooltip.1")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.academy.misaka_tower.tooltip.2")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.academy.misaka_tower.tooltip.3")
                .withStyle(ChatFormatting.DARK_AQUA));
    }
}
