package org.academy.addon.common.world.item;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.academy.addon.common.darkmatter.DarkmatterBlockProfile;
import org.academy.addon.common.darkmatter.DarkmatterShape;
import org.academy.addon.common.darkmatter.DarkmatterShapingProfile;
import org.academy.addon.common.world.level.block.DarkmatterConfigurableBlock;
import org.academy.addon.registry.AddonItemDataComponents;
import org.academy.addon.server.ability.darkmatter.DarkmatterBlocks;
import org.academy.addon.server.ability.darkmatter.RealShaping;

public final class DarkmatterBlockItem extends BlockItem implements DarkmatterShapedItem {
    public DarkmatterBlockItem(DarkmatterConfigurableBlock block, Properties properties) {
        super(block, properties
                .component(AddonItemDataComponents.DARKMATTER_SHAPING_PROFILE.get(),
                        DarkmatterShapingProfile.DEFAULT)
                .component(AddonItemDataComponents.DARKMATTER_BLOCK_PROFILE.get(),
                        DarkmatterBlockProfile.DEFAULT));
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        var stack = context.getItemInHand();
        var profile = profile(stack);
        if (!profile.behavior().realShaping()) return super.useOn(context);
        if (context.getLevel().isClientSide()) return InteractionResult.SUCCESS;
        var hit = new BlockHitResult(context.getClickLocation(), context.getClickedFace(),
                context.getClickedPos(), context.isInside());
        if (!(context.getPlayer() instanceof ServerPlayer player)
                || !RealShaping.place(player, context.getHand(), hit, profile, () -> true))
            return InteractionResult.FAIL;
        stack.consume(1, player);
        return InteractionResult.SUCCESS;
    }

    @Override
    public boolean isEnchantable(ItemStack stack) {
        return true;
    }

    @Override
    public int getEnchantmentValue() {
        return DarkmatterNativeItemSupport.ENCHANTABILITY;
    }

    @Override
    public DarkmatterShape darkmatterShape() {
        return DarkmatterShape.BLOCK;
    }

    @Override
    public boolean usesDarkmatterIntegrity() {
        return false;
    }

    public static DarkmatterBlockProfile profile(ItemStack stack) {
        return stack.getOrDefault(AddonItemDataComponents.DARKMATTER_BLOCK_PROFILE.get(),
                DarkmatterBlockProfile.DEFAULT);
    }

    public static void setProfile(ItemStack stack, DarkmatterBlockProfile profile) {
        stack.set(AddonItemDataComponents.DARKMATTER_BLOCK_PROFILE.get(), profile);
    }

    @Override
    protected boolean placeBlock(BlockPlaceContext context, BlockState state) {
        if (!super.placeBlock(context, state)) return false;
        if (context.getLevel() instanceof ServerLevel server) {
            var player = context.getPlayer();
            DarkmatterBlocks.initialize(server, context.getClickedPos(), player == null ? null : player.getUUID(),
                    profile(context.getItemInHand()), player);
        }
        return true;
    }
}
