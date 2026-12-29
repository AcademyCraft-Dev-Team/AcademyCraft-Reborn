package org.academy.api.server.ability.electromaster;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.GameMasterBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
import org.academy.api.common.ability.electromaster.MagneticTargets;
import org.academy.api.server.ability.AbilityEffectPolicy;
import org.academy.api.server.ability.SkillTuning;
import org.academy.internal.common.ability.Skills;

import java.util.Comparator;
import java.util.function.BooleanSupplier;

import static org.academy.api.server.ability.WorldBlockTargets.hasChunkAt;

/** Plans a single protected world-to-hotbar or hotbar-to-world transfer. */
public final class MagneticTransfer {
    private MagneticTransfer() {}

    public record Plan(boolean magnetic, BooleanSupplier move) {}

    public static Plan plan(ServerPlayer player, BlockPos pos, int hotbarSlot, boolean collect) {
        return plan(player.level(), player, pos, hotbarSlot, collect);
    }

    public static Plan plan(ServerLevel level, ServerPlayer player, BlockPos pos, int hotbarSlot, boolean collect) {
        var inventory = player.getInventory();
        if (hotbarSlot < 1 || hotbarSlot > 9) throw new IllegalArgumentException("Hotbar slot must be between 1 and 9");
        int slot = hotbarSlot - 1;
        if (level.getServer() != player.level().getServer() || !level.getServer().isSameThread()
                || !player.mayBuild() || !level.mayInteract(player, pos)
                || !hasChunkAt(level, pos) || !level.isInWorldBounds(pos) || !level.getWorldBorder().isWithinBounds(pos)
                || player.blockActionRestricted(level, pos, player.gameMode.getGameModeForPlayer())) {
            throw new IllegalArgumentException("Magnetic transfer target is protected");
        }
        var state = level.getBlockState(pos);
        var stored = inventory.getItem(slot);
        if (!collect) {
            if (stored.isEmpty() || !state.isAir()) throw new IllegalArgumentException("Magnetic transfer needs an item and an empty block");
            var item = stored.copyWithCount(1);
            var blockItem = item.getItem() instanceof BlockItem block ? block : null;
            boolean magnetic = MagneticTargets.isMagnetic(item)
                    || blockItem != null && MagneticTargets.isMagnetic(blockItem.getBlock().defaultBlockState());
            return new Plan(magnetic, () -> {
                boolean moved;
                if (blockItem == null) {
                    var center = Vec3.atCenterOf(pos);
                    var drop = new ItemEntity(level, center.x, center.y, center.z, item);
                    drop.setDeltaMovement(Vec3.ZERO);
                    moved = level.addFreshEntity(drop);
                    if (moved && !magnetic) MagneticImbuement.apply(level, drop);
                } else {
                    var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
                    var context = new BlockPlaceContext(level, player, InteractionHand.MAIN_HAND, item, hit);
                    moved = context.getClickedPos().equals(pos) && blockItem.place(context).consumesAction();
                }
                if (moved) {
                    stored.shrink(1);
                    inventory.setChanged();
                }
                return moved;
            });
        }

        if (!state.isAir()) {
            var block = state.getBlock();
            if (AbilityEffectPolicy.blockDestruction(level) == AbilityEffectPolicy.Decision.DENY
                    || !SkillTuning.allowBlockDestruction(player, Skills.MAGNET_MANIPULATION.get())
                    || state.getDestroySpeed(level, pos) < 0 || state.hasBlockEntity()
                    || state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                    || state.hasProperty(BlockStateProperties.BED_PART)
                    || block instanceof GameMasterBlock && !player.canUseGameMasterBlocks()) {
                throw new IllegalArgumentException("Magnetic transfer cannot collect this block");
            }
            var item = new ItemStack(block.asItem());
            if (space(stored, item) < 1) throw new IllegalArgumentException("Hotbar slot cannot hold the collected block");
            return new Plan(MagneticTargets.isMagnetic(state), () -> {
                if (NeoForge.EVENT_BUS.post(new BreakBlockEvent(level, pos, state, player)).isCanceled()
                        || level.getBlockState(pos) != state || inventory.getItem(slot) != stored
                        || !level.destroyBlock(pos, false, player)) return false;
                insert(player, slot, stored, item);
                return true;
            });
        }
        var drop = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos), candidate ->
                        candidate.isAlive() && space(stored, candidate.getItem()) > 0).stream()
                .min(Comparator.<ItemEntity, Boolean>comparing(candidate -> !MagneticTargets.isMagnetic(candidate))
                        .thenComparingInt(ItemEntity::getId))
                .orElseThrow(() -> new IllegalArgumentException("No dropped item fits the specified hotbar slot"));
        return new Plan(MagneticTargets.isMagnetic(drop), () -> {
            var item = drop.getItem();
            int count = Math.min(space(stored, item), item.getCount());
            if (!drop.isAlive() || count <= 0) return false;
            insert(player, slot, stored, item.copyWithCount(count));
            if (count == item.getCount()) drop.discard();
            else drop.setItem(item.copyWithCount(item.getCount() - count));
            return true;
        });
    }

    private static int space(ItemStack current, ItemStack incoming) {
        if (incoming.isEmpty()) return 0;
        if (current.isEmpty()) return incoming.getMaxStackSize();
        return ItemStack.isSameItemSameComponents(current, incoming)
                ? current.getMaxStackSize() - current.getCount() : 0;
    }

    private static void insert(ServerPlayer player, int slot, ItemStack current, ItemStack incoming) {
        if (current.isEmpty()) player.getInventory().setItem(slot, incoming);
        else current.grow(incoming.getCount());
        player.getInventory().setChanged();
    }
}
