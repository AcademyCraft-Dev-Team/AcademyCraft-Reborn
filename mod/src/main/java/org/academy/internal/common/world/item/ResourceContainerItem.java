package org.academy.internal.common.world.item;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;
import org.academy.api.common.ability.AbilityResourceItem;
import org.academy.api.server.ability.PortableAbilityResources;
import org.academy.internal.server.ability.AbilitySystemServer;

import java.util.Locale;
import java.util.function.Consumer;

public final class ResourceContainerItem extends Item implements AbilityResourceItem {
    public static final int CAPACITY = 2048;
    private static final int FILL_INTERVAL_TICKS = 20;
    private static final float INITIAL_FILL = 16;
    private static final float MAX_FILL_PER_SECOND = 128;
    private static final float MAX_FILL_REFERENCE_CP = 1000;
    private final Type type;

    public ResourceContainerItem(Properties properties, Type type) {
        super(properties.stacksTo(1).component(ItemDataComponents.STORED_MP.get(), 0f));
        this.type = type;
    }

    @Override
    public Type resourceType() {
        return type;
    }

    @Override
    public float getResourceCapacity(ItemStack stack) {
        return CAPACITY;
    }

    @Override
    public float getResourceStored(ItemStack stack) {
        float value = stack.getOrDefault(ItemDataComponents.STORED_MP.get(), 0f);
        return Float.isFinite(value) ? Math.clamp(value, 0, CAPACITY) : 0;
    }

    @Override
    public float receiveResource(ItemStack stack, float amount, boolean simulate) {
        if (!stack.is(this) || !Float.isFinite(amount) || amount <= 0) return 0;
        float received = Math.min(amount, CAPACITY - getResourceStored(stack));
        if (!simulate && received > 0)
            stack.set(ItemDataComponents.STORED_MP.get(), getResourceStored(stack) + received);
        return received;
    }

    @Override
    public float extractResource(ItemStack stack, float amount, boolean simulate) {
        if (!stack.is(this) || !Float.isFinite(amount) || amount <= 0) return 0;
        float extracted = Math.min(amount, getResourceStored(stack));
        if (!simulate && extracted > 0)
            stack.set(ItemDataComponents.STORED_MP.get(), getResourceStored(stack) - extracted);
        return extracted;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (player.getCooldowns().isOnCooldown(stack)) return InteractionResult.FAIL;
        if (player instanceof ServerPlayer serverPlayer) {
            if (!PortableAbilityResources.canFill(serverPlayer, stack)) {
                player.sendOverlayMessage(Component.translatable(type == Type.COMPRESSED_AIR
                        ? "message.academy.resource_container.requires_air" : "message.academy.resource_container.requires_electro"));
                return InteractionResult.FAIL;
            }
            if (fillFailed(serverPlayer, stack, INITIAL_FILL)) return InteractionResult.FAIL;
        }
        player.startUsingItem(hand);
        return InteractionResult.CONSUME;
    }

    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remainingUseDuration) {
        if (!(entity instanceof ServerPlayer player)) return;
        int elapsed = getUseDuration(stack, entity) - remainingUseDuration;
        if (elapsed <= 0 || elapsed % FILL_INTERVAL_TICKS != 0) return;
        float maxCp = AbilitySystemServer.getSystem(player).getPlayerMaxCP(player.getUUID());
        float rate = Math.clamp(MAX_FILL_PER_SECOND * (maxCp / MAX_FILL_REFERENCE_CP),
                INITIAL_FILL, MAX_FILL_PER_SECOND);
        if (fillFailed(player, stack, rate) || getResourceStored(stack) >= CAPACITY) player.stopUsingItem();
    }

    private boolean fillFailed(ServerPlayer player, ItemStack stack, float limit) {
        float received = PortableAbilityResources.fill(player, stack, limit);
        if (received <= 0) {
            player.sendOverlayMessage(Component.translatable(getResourceStored(stack) >= CAPACITY
                    ? "message.academy.resource_container.full" : "message.academy.resource_container.no_cp", CAPACITY));
            return true;
        }
        player.getCooldowns().addCooldown(stack, FILL_INTERVAL_TICKS);
        player.sendOverlayMessage(Component.translatable("message.academy.resource_container.filled",
                stack.getHoverName(), String.format(Locale.ROOT, "%.1f", getResourceStored(stack)), CAPACITY));
        return false;
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return 72000;
    }

    @Override
    public ItemUseAnimation getUseAnimation(ItemStack stack) {
        return ItemUseAnimation.NONE;
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return true;
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        return Math.round(13f * getResourceStored(stack) / CAPACITY);
    }

    @Override
    public int getBarColor(ItemStack stack) {
        return type == Type.COMPRESSED_AIR ? 0x82CBD9 : 0xA2A9B0;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display,
                                Consumer<Component> tooltip, TooltipFlag flag) {
        tooltip.accept(Component.translatable("tooltip.academy.resource_container.stored",
                String.format(Locale.ROOT, "%.1f", getResourceStored(stack)), CAPACITY));
        tooltip.accept(Component.translatable("tooltip.academy.resource_container.fill"));
        tooltip.accept(Component.translatable("tooltip.academy.resource_container.order"));
    }
}
