package org.academy.internal.common.world.item;

import net.minecraft.world.InteractionResultHolder;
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
import net.minecraft.world.level.Level;
import org.academy.api.common.ability.AbilityResourceItem;
import org.academy.internal.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.PortableAbilityResources;

import java.util.Locale;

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

    @Override public Type resourceType() { return type; }
    @Override public float getResourceCapacity(ItemStack stack) { return CAPACITY; }
    @Override public float getResourceStored(ItemStack stack) {
        float value = stack.getOrDefault(ItemDataComponents.STORED_MP.get(), 0f);
        return Float.isFinite(value) ? Math.clamp(value, 0, CAPACITY) : 0;
    }

    @Override public float receiveResource(ItemStack stack, float amount, boolean simulate) {
        if (!stack.is(this) || !Float.isFinite(amount) || amount <= 0) return 0;
        float received = Math.min(amount, CAPACITY - getResourceStored(stack));
        if (!simulate && received > 0) stack.set(ItemDataComponents.STORED_MP.get(), getResourceStored(stack) + received);
        return received;
    }

    @Override public float extractResource(ItemStack stack, float amount, boolean simulate) {
        if (!stack.is(this) || !Float.isFinite(amount) || amount <= 0) return 0;
        float extracted = Math.min(amount, getResourceStored(stack));
        if (!simulate && extracted > 0) stack.set(ItemDataComponents.STORED_MP.get(), getResourceStored(stack) - extracted);
        return extracted;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (player.getCooldowns().isOnCooldown(stack.getItem())) return InteractionResultHolder.fail(player.getItemInHand(hand));
        if (player instanceof ServerPlayer serverPlayer) {
            if (!PortableAbilityResources.canFill(serverPlayer, stack)) {
                player.displayClientMessage(Component.translatable(type == Type.COMPRESSED_AIR
                        ? "message.academy.resource_container.requires_air" : "message.academy.resource_container.requires_electro"), true);
                return InteractionResultHolder.fail(player.getItemInHand(hand));
            }
            if (fillFailed(serverPlayer, stack, INITIAL_FILL)) return InteractionResultHolder.fail(player.getItemInHand(hand));
        }
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(player.getItemInHand(hand));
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
            player.displayClientMessage(Component.translatable(getResourceStored(stack) >= CAPACITY
                    ? "message.academy.resource_container.full" : "message.academy.resource_container.no_cp", CAPACITY), true);
            return true;
        }
        player.getCooldowns().addCooldown(stack.getItem(), FILL_INTERVAL_TICKS);
        player.displayClientMessage(Component.translatable("message.academy.resource_container.filled",
                stack.getHoverName(), String.format(Locale.ROOT, "%.1f", getResourceStored(stack)), CAPACITY), true);
        return false;
    }

    @Override public int getUseDuration(ItemStack stack, LivingEntity entity) { return 72000; }
    @Override public UseAnim getUseAnimation(ItemStack stack) { return UseAnim.NONE; }
    @Override public boolean isBarVisible(ItemStack stack) { return true; }
    @Override public int getBarWidth(ItemStack stack) { return Math.round(13f * getResourceStored(stack) / CAPACITY); }
    @Override public int getBarColor(ItemStack stack) { return type == Type.COMPRESSED_AIR ? 0x82CBD9 : 0xA2A9B0; }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.academy.resource_container.stored",
                String.format(Locale.ROOT, "%.1f", getResourceStored(stack)), CAPACITY));
        tooltip.add(Component.translatable("tooltip.academy.resource_container.fill"));
        tooltip.add(Component.translatable("tooltip.academy.resource_container.order"));
    }
}
