package org.academy.internal.common.ability.teleport.chunk;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;
import org.academy.internal.common.world.level.block.Blocks;
import org.academy.internal.common.world.level.block.MultiBlock;
import org.academy.internal.common.world.level.block.entity.AbilityDeveloperBlockEntity;
import org.academy.internal.common.world.level.block.entity.WirelessNodeBlockEntity;
import org.academy.internal.server.world.level.storage.WirelessNetworkData;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Whole-chunk device relocation in the isolated flat regression world. */
public final class ChunkDevicesSmoke {
    private static final BlockPos MAIN = new BlockPos(24, 100, 31);
    private static final BlockPos NODE = new BlockPos(20, 100, 24);
    private static final String NODE_NAME = "chunk_swap_fixture";
    private static final int SHIFT = 32;

    private ChunkDevicesSmoke() {}

    public static CompletableFuture<Void> verify(ServerPlayer player) {
        var level = player.level();
        var first = level.getChunk(1, 1);
        var second = level.getChunk(1, 2);
        var firstTarget = level.getChunk(3, 1);
        var secondTarget = level.getChunk(3, 2);
        var destination = MAIN.east(SHIFT);
        var emptyFront = rainHeight(level, destination);
        var emptyBack = rainHeight(level, destination.south());
        check(emptyFront < MAIN.getY() && emptyBack < MAIN.getY(), "Expected open sky at the destination");
        placeDevices(player);
        checkDeveloper(level, MAIN, destination);

        // Only the first column of the north-facing machine belongs to the first chunk.
        var originalMain = level.getBlockEntity(MAIN);
        var originalNode = level.getBlockEntity(NODE);
        try {
            ChunkRegionSwap.apply(level, first, firstTarget,
                    ChunkLeapRegion.ofChunks(level.dimension(), 1, 1, 1, 1),
                    ChunkLeapRegion.ofChunks(level.dimension(), 3, 1, 1, 1), false, player);
            throw new AssertionError("Single-pair swap split a developer across two chunks");
        } catch (IllegalArgumentException expected) {
            check(level.getBlockEntity(MAIN) == originalMain && level.getBlockEntity(NODE) == originalNode,
                    "Rejected swap detached block entities");
        }
        checkDeveloper(level, MAIN, destination);
        checkNode(player, NODE, NODE.east(SHIFT));
        check(rainHeight(level, MAIN) == 102 && rainHeight(level, MAIN.south()) == 103,
                "Developer roof was missing before the batch");

        var result = ChunkRegionSwap.applyBatch(level, level, List.of(
                new ChunkRegionSwap.Pair(first, firstTarget),
                new ChunkRegionSwap.Pair(second, secondTarget)), false, player);
        checkDeveloper(level, destination, MAIN);
        checkNode(player, NODE.east(SHIFT), NODE);
        check(rainHeight(level, MAIN) == emptyFront && rainHeight(level, MAIN.south()) == emptyBack,
                "Rain still stops at the original roof");
        check(rainHeight(level, destination) == 102 && rainHeight(level, destination.south()) == 103,
                "Rain ignores the relocated roof");
        return result.lightingTask();
    }

    private static void placeDevices(ServerPlayer player) {
        var level = player.level();
        var developer = Blocks.ABILITY_DEVELOPER.get();
        var state = developer.defaultBlockState().setValue(MultiBlock.TYPE, MultiBlock.MultiBlockType.MAIN)
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH);
        level.setBlock(MAIN, state, Block.UPDATE_CLIENTS);
        developer.setPlacedBy(level, MAIN, state, player, ItemStack.EMPTY);
        ((AbilityDeveloperBlockEntity) level.getBlockEntity(MAIN)).setEnergyStored(12_345);

        var node = Blocks.WIRELESS_NODE.get();
        level.setBlock(NODE, node.defaultBlockState(), Block.UPDATE_CLIENTS);
        check(WirelessNetworkData.get(level).registerNode(NODE, NODE_NAME, "fixture", 17, 5),
                "Unable to register the test wireless node");
        node.setPlacedBy(level, NODE, node.defaultBlockState(), player, ItemStack.EMPTY);
        ((WirelessNodeBlockEntity) level.getBlockEntity(NODE)).setEnergyStored(54_321);
    }

    private static void checkDeveloper(ServerLevel level, BlockPos main, BlockPos empty) {
        var block = Blocks.ABILITY_DEVELOPER.get();
        var root = level.getBlockEntity(main);
        var parts = MultiBlock.getRotatedSubjectBlocks(main, Direction.NORTH, block.getSubBlocks());
        parts.add(main);
        for (var pos : parts) {
            check(level.getBlockEntity(pos) instanceof AbilityDeveloperBlockEntity part
                            && part.getBlockPos().equals(pos) && part.isMain() == main.equals(pos)
                            && main.equals(part.mainPos) && block.getMainBlockEntity(level, pos) == root
                            && part.getEnergyStored() == 12_345,
                    "Developer part has a stale main position or energy at " + pos);
            var opposite = pos.offset(empty.subtract(main));
            check(level.isEmptyBlock(opposite) && level.getBlockEntity(opposite) == null,
                    "Unexpected developer remnant at " + opposite);
        }
    }

    private static void checkNode(ServerPlayer player, BlockPos pos, BlockPos empty) {
        var level = player.level();
        var data = WirelessNetworkData.get(level);
        var config = data.getNodeConfig(pos);
        check(config != null && config.radius == 17 && config.maxConnections == 5 && config.checkPassword("fixture")
                        && pos.equals(data.findNodePositionByName(NODE_NAME)) && data.getNodeConfig(empty) == null,
                "Wireless config or name index did not follow the node to " + pos);
        check(level.getBlockEntity(pos) instanceof WirelessNodeBlockEntity node
                        && node.getBlockPos().equals(pos) && node.getEnergyStored() == 54_321
                        && player.getUUID().equals(node.getOwnerUuid())
                        && level.isEmptyBlock(empty) && level.getBlockEntity(empty) == null,
                "Wireless node data did not follow the block to " + pos);
    }

    private static int rainHeight(ServerLevel level, BlockPos pos) {
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING, pos.getX(), pos.getZ());
    }

    private static void check(boolean valid, String detail) {
        if (!valid) throw new AssertionError(detail);
    }
}
