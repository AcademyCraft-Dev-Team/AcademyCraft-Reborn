package org.academy.internal.common.world.item;

import net.minecraft.world.InteractionResultHolder;
import org.jspecify.annotations.Nullable;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.academy.internal.common.misaka.MisakaOrbitalChargeDisplay;
import org.academy.internal.server.misaka.MisakaOrbitalCharge;
import org.academy.internal.server.misaka.MisakaOrbitalStrikeSupport;
import org.academy.internal.server.world.level.storage.MisakaRelayEntry;

import java.util.Optional;
import java.util.UUID;

public final class LaserDesignatorItem extends Item {
    public LaserDesignatorItem(Properties properties) {
        super(properties.stacksTo(1));
    }

    public static Optional<UUID> boundSatellite(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.is(Items.LASER_DESIGNATOR.get())) {
            return Optional.empty();
        }
        return Optional.ofNullable(stack.get(ItemDataComponents.DESIGNATOR_SATELLITE_ID.get()));
    }

    public static void bind(ItemStack stack, UUID satelliteId) {
        stack.set(ItemDataComponents.DESIGNATOR_SATELLITE_ID.get(), satelliteId);
    }

    public static void unbind(ItemStack stack) {
        stack.remove(ItemDataComponents.DESIGNATOR_SATELLITE_ID.get());
    }

    public static boolean isDesignator(@Nullable ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.is(Items.LASER_DESIGNATOR.get());
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.isShiftKeyDown()) {
            if (!level.isClientSide()) {
                var eye = player.getEyePosition();
                var look = player.getViewVector(1.0f);
                var end = eye.add(look.scale(MisakaOrbitalStrikeSupport.DESIGNATOR_RANGE));
                BlockHitResult airCheck = level.clip(new ClipContext(
                        eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player
                ));
                if (airCheck.getType() == HitResult.Type.BLOCK) {
                    return InteractionResultHolder.pass(player.getItemInHand(hand));
                }
                unbind(stack);
                if (player instanceof ServerPlayer serverPlayer) {
                    MisakaOrbitalCharge.clear(serverPlayer);
                    serverPlayer.displayClientMessage(Component.translatable("message.academy.laser_designator_unbound"), true);
                }
            }
            return InteractionResultHolder.success(player.getItemInHand(hand));
        }

        UUID satId = boundSatellite(stack).orElse(null);
        if (satId == null) {
            if (!level.isClientSide() && player instanceof ServerPlayer serverPlayer) {
                serverPlayer.displayClientMessage(Component.translatable("message.academy.laser_designator_unbound_need"), true);
            }
            return InteractionResultHolder.fail(player.getItemInHand(hand));
        }

        player.startUsingItem(hand);
        return InteractionResultHolder.consume(player.getItemInHand(hand));
    }

    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remainingUseDuration) {
        if (level.isClientSide() || !(entity instanceof ServerPlayer player)) {
            return;
        }
        UUID satId = boundSatellite(stack).orElse(null);
        if (satId == null) {
            player.stopUsingItem();
            MisakaOrbitalCharge.clear(player);
            return;
        }
        boolean fired = MisakaOrbitalCharge.tickCharge(
                player,
                satId,
                p -> MisakaOrbitalCharge.clipTarget(p, MisakaOrbitalStrikeSupport.DESIGNATOR_RANGE)
        );
        if (fired) {
            player.stopUsingItem();
        }
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeLeft) {
        if (!level.isClientSide() && entity instanceof ServerPlayer player) {
            MisakaOrbitalCharge.onReleased(player);
        }
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return 72000;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.BOW;
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return MisakaOrbitalChargeDisplay.isActive();
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        return Math.round(MisakaOrbitalChargeDisplay.progress() * 13.0f);
    }

    @Override
    public int getBarColor(ItemStack stack) {
        float p = MisakaOrbitalChargeDisplay.progress();
        int r = (int) ((1.0f - p) * 80 + p * 40);
        int g = (int) ((1.0f - p) * 180 + p * 220);
        int b = (int) ((1.0f - p) * 255 + p * 120);
        return (r << 16) | (g << 8) | b;
    }

    @Override
    public void appendHoverText(
            ItemStack stack,
            TooltipContext context,
            List<Component> tooltipAdder,
            TooltipFlag flag
    ) {
        boundSatellite(stack).ifPresentOrElse(
                id -> tooltipAdder.add(Component.translatable(
                        "item.academy.laser_designator.bound",
                        MisakaRelayEntry.shortId(id)
                )),
                () -> tooltipAdder.add(Component.translatable("item.academy.laser_designator.unbound"))
        );
        tooltipAdder.add(Component.translatable("item.academy.laser_designator.charge_hint"));
    }
}
