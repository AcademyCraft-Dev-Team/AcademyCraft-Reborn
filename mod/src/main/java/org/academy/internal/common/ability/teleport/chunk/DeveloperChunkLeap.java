package org.academy.internal.common.ability.teleport.chunk;

import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.DevelopmentSource;
import org.academy.api.common.vanilla.OpenScreenPacket;
import org.academy.internal.common.ability.teleport.TeleportDevices;
import org.academy.internal.common.world.level.block.AbilityDeveloperBlock;
import org.academy.internal.common.world.level.block.MultiBlock;
import org.academy.internal.common.world.level.block.entity.AbilityDeveloperBlockEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

final class DeveloperChunkLeap {
    private DeveloperChunkLeap() {
    }

    static void place(ServerPlayer player, BlockPos pos) {
        var level = player.serverLevel();
        var block = org.academy.internal.common.world.level.block.Blocks.ABILITY_DEVELOPER.get();
        var state = block.defaultBlockState().setValue(MultiBlock.TYPE, MultiBlock.MultiBlockType.MAIN)
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH);
        level.setBlock(pos, state, 2);
        block.setPlacedBy(level, pos, state, player, ItemStack.EMPTY);
        if (!(level.getBlockEntity(pos) instanceof AbilityDeveloperBlockEntity main)) {
            throw new IllegalStateException("Missing ability developer at " + pos);
        }
        main.receiveEnergy(123, false);
        level.setBlock(pos.east(2), Blocks.CHEST.defaultBlockState(), 2);
        if (!(level.getBlockEntity(pos.east(2)) instanceof ChestBlockEntity chest)) {
            throw new IllegalStateException("Missing chest at " + pos.east(2));
        }
        chest.setItem(0, new ItemStack(Items.APPLE, 7));
    }

    static void checkPartialSelection(GameTestHelper helper, BlockPos source, BlockPos dest) {
        var level = helper.getLevel();
        var original = level.getBlockEntity(source);
        var pair = new ChunkRegionSwap.Pair(level.getChunkAt(source), level.getChunkAt(dest));
        try {
            ChunkRegionSwap.plan(level, level, List.of(pair));
            helper.assertTrue(false, "Partial leap accepted a split developer");
        } catch (TeleportDevices.Refusal refusal) {
            helper.assertTrue("teleport.reason.incomplete_device".equals(refusal.getMessage()),
                    "Unexpected partial selection refusal: " + refusal);
        }
        helper.assertTrue(original instanceof AbilityDeveloperBlockEntity && level.getBlockEntity(source) == original
                && level.isEmptyBlock(dest), "Partial selection modified the world");
    }

    static void verify(GameTestHelper helper, ServerPlayer player, BlockPos source, BlockPos dest,
                       Supplier<List<OpenScreenPacket>> screens) {
        var level = player.serverLevel();
        var block = org.academy.internal.common.world.level.block.Blocks.ABILITY_DEVELOPER.get();
        var parts = new ArrayList<>(MultiBlock.getRotatedSubjectBlocks(dest, Direction.NORTH, block.getSubBlocks()));
        parts.add(dest);
        var main = (AbilityDeveloperBlockEntity) level.getBlockEntity(dest);
        helper.assertTrue(main != null && main.isMain() && dest.equals(main.mainPos) && main.getEnergyStored() == 123,
                "Developer main or stored energy did not move");
        player.moveTo(dest.getX() + 1.5, dest.getY(), dest.getZ() + 1.5, 0, 0);
        for (var pos : parts) {
            helper.assertTrue(level.isEmptyBlock(pos.subtract(dest).offset(source)), "Source part remained at " + pos);
            helper.assertTrue(block.getMainBlockEntity(level, pos) == main, "Stale main at " + pos);
            var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.EAST, pos, false);
            level.getBlockState(pos).useWithoutItem(level, player, hit);
            var packets = screens.get();
            helper.assertTrue(packets.size() == 1, "Expected one screen from " + pos + ", got " + packets.size());
            var screen = packets.getFirst();
            var data = Unpooled.wrappedBuffer(screen.getDataPayload());
            try {
                helper.assertTrue(AbilityDeveloperBlock.ABILITY_DEVELOPER_SCREEN.equals(screen.getScreenName())
                                && DevelopmentSource.block(dest).equals(DevelopmentSource.CODEC.decode(data)),
                        "Screen points at the wrong machine from " + pos);
            } finally {
                data.release();
            }
        }
        level.destroyBlock(parts.getFirst(), true, player);
        helper.assertTrue(parts.stream().allMatch(level::isEmptyBlock), "Orphaned developer parts after removal");
        helper.assertTrue(level.isEmptyBlock(source.east(2))
                && level.getBlockEntity(dest.east(2)) instanceof ChestBlockEntity chest
                && chest.countItem(Items.APPLE) == 7, "Chest inventory changed during leap");
        var drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(dest).inflate(4));
        var machines = drops.stream().map(ItemEntity::getItem).filter(stack -> stack.is(block.asItem()))
                .mapToInt(ItemStack::getCount).sum();
        helper.assertTrue(machines == 1, "Expected one machine at " + dest + ", got " + machines
                + ", ticking=" + level.isPositionEntityTicking(dest) + ", drops=" + drops);
        helper.assertTrue(drops.stream().noneMatch(item -> item.getItem().is(Items.APPLE)), "Inventory spilled");
        helper.assertTrue(level.getEntitiesOfClass(ItemEntity.class, new AABB(source).inflate(4)).isEmpty(),
                "Drops at the source after leap");
    }
}
