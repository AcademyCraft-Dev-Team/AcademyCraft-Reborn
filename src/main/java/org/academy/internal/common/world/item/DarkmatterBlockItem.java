package org.academy.internal.common.world.item;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.academy.api.common.ability.darkmatter.DarkmatterBlockProfile;
import org.academy.api.common.ability.darkmatter.DarkmatterShape;
import org.academy.api.common.ability.darkmatter.DarkmatterShapingProfile;
import org.academy.api.server.ability.darkmatter.DarkmatterBlocks;
import org.academy.internal.common.world.level.block.DarkmatterConfigurableBlock;

import javax.annotation.Nullable;

/**
 * Block item carrying the per-placement physical profile selected in the shaping editor.
 */
public final class DarkmatterBlockItem extends BlockItem implements DarkmatterShapedItem {
    public DarkmatterBlockItem(DarkmatterConfigurableBlock block, Properties properties) {
        super(block, DarkmatterNativeItemSupport.enchantableProperties(properties)
                .component(ItemDataComponents.DARKMATTER_SHAPING_PROFILE.get(),
                        DarkmatterShapingProfile.DEFAULT)
                .component(ItemDataComponents.DARKMATTER_BLOCK_PROFILE.get(),
                        DarkmatterBlockProfile.DEFAULT));
    }

    @Override
    public net.minecraft.world.InteractionResult useOn(net.minecraft.world.item.context.UseOnContext context) {
        var stack = context.getItemInHand();
        var profile = profile(stack);
        if (!profile.behavior().realShaping()) return super.useOn(context);
        if (context.getLevel().isClientSide()) return net.minecraft.world.InteractionResult.SUCCESS;
        var hit = new net.minecraft.world.phys.BlockHitResult(context.getClickLocation(), context.getClickedFace(),
                context.getClickedPos(), context.isInside());
        if (!(context.getPlayer() instanceof net.minecraft.server.level.ServerPlayer player)
                || !org.academy.api.server.ability.darkmatter.RealShaping.place(player, context.getHand(), hit, profile, () -> true))
            return net.minecraft.world.InteractionResult.FAIL;
        stack.consume(1, player);
        return net.minecraft.world.InteractionResult.SUCCESS;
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
        return stack.getOrDefault(ItemDataComponents.DARKMATTER_BLOCK_PROFILE.get(),
                DarkmatterBlockProfile.DEFAULT);
    }

    public static void setProfile(ItemStack stack, DarkmatterBlockProfile profile) {
        stack.set(ItemDataComponents.DARKMATTER_BLOCK_PROFILE.get(), profile);
    }

    @Override
    protected boolean updateCustomBlockEntityTag(
            BlockPos pos,
            Level level,
            @Nullable Player player,
            ItemStack stack,
            BlockState state
    ) {
        var updated = super.updateCustomBlockEntityTag(pos, level, player, stack, state);
        return level instanceof ServerLevel server
                && DarkmatterBlocks.initialize(server, pos, player == null ? null : player.getUUID(), profile(stack), player)
                || updated;
    }
}
