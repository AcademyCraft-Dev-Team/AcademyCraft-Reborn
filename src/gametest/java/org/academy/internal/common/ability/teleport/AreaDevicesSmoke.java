package org.academy.internal.common.ability.teleport;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import org.academy.api.server.wireless.WirelessManager;
import org.academy.internal.common.ability.teleport.area.AreaTeleportState.Region;
import org.academy.internal.common.ability.teleport.area.AreaTeleportState.Transform;
import org.academy.internal.common.ability.teleport.skills.lv4.area.AreaTeleportStart;
import org.academy.internal.common.world.level.block.Blocks;
import org.academy.internal.common.world.level.block.MultiBlock;
import org.academy.internal.common.world.level.block.entity.AbilityDeveloperBlockEntity;
import org.academy.internal.common.world.level.block.entity.EnergyLaserTowerBlockEntity;
import org.academy.internal.common.world.level.block.entity.WindGenBaseBlockEntity;
import org.academy.internal.common.world.level.block.entity.WirelessNodeBlockEntity;
import org.academy.internal.server.world.level.storage.MisakaRelayEntry;
import org.academy.internal.server.world.level.storage.MisakaRelayRegistry;
import org.academy.internal.server.world.level.storage.WirelessNetworkData;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static net.minecraft.world.level.block.Blocks.GOLD_BLOCK;

/** Area teleport, network relocation and survival harvesting in the isolated flat regression world. */
public final class AreaDevicesSmoke {
    private static final BlockPos START = new BlockPos(-28, 100, -28);
    private static final BlockPos TURN = new BlockPos(-26, 100, -11);
    private static final BlockPos FLIP = new BlockPos(-4, 100, -6);
    private static final BlockPos FAR = new BlockPos(-8, 100, -27);
    private static final String NODE_NAME = "area_swap_fixture";

    private AreaDevicesSmoke() {}

    public static void verify(ServerPlayer player) {
        for (var corner : List.of(START, TURN, FLIP, FAR)) player.level().getChunkAt(corner);
        checkDevelopersAndNode(player);
        checkWindGenerator(player);
        checkBoundTower(player);
    }

    private static void checkDevelopersAndNode(ServerPlayer player) {
        var level = player.level();
        var dimension = level.dimension();
        var main = START.east(3);
        placeDeveloper(player, main, Direction.NORTH, 12_345);
        var node = Blocks.WIRELESS_NODE.get();
        level.setBlock(START, node.defaultBlockState(), Block.UPDATE_CLIENTS);
        check(WirelessNetworkData.get(level).registerNode(START, NODE_NAME, "fixture", 5, 4),
                "Failed to register area test node");
        node.setPlacedBy(level, START, node.defaultBlockState(), player, ItemStack.EMPTY);
        WirelessManager.handleConnect(player, level, main, NODE_NAME, "fixture");
        checkPartialSelections(player, main);
        checkDeveloper(level, main, Direction.NORTH, 12_345, START);

        var original = new Region(dimension, START, START.offset(3, 2, 2));
        var rotated = new Region(dimension, TURN, TURN.offset(2, 2, 3));
        var rotatedNode = TURN.east(2);
        check(AreaTeleportStart.Server.move(level, player, original, rotated, Transform.ROTATE_90, false, false),
                "Could not rotate a complete developer and node");
        checkEmpty(level, original);
        checkDeveloper(level, rotatedNode.south(3), Direction.EAST, 12_345, rotatedNode);
        checkMovedNode(level, START, rotatedNode, Set.of(rotatedNode.south(3)));
        level.setBlock(main, GOLD_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);

        // Reuse the previous machine's footprint to expose stale main positions on either side.
        var mirrored = new Region(dimension, FLIP, FLIP.offset(2, 2, 3));
        var finalMain = FLIP.south(3);
        var otherMain = TURN.south(3);
        placeDeveloper(player, finalMain.east(2), Direction.EAST, 54_321);
        check(AreaTeleportStart.Server.move(level, player, rotated, mirrored, Transform.MIRROR_X, true, false),
                "Could not mirror-swap two complete developers");
        checkDeveloper(level, finalMain, Direction.WEST, 12_345, FLIP);
        checkDeveloper(level, otherMain, Direction.WEST, 54_321, null);
        checkMovedNode(level, rotatedNode, FLIP, Set.of(finalMain));

        check(AreaTeleportStart.Server.move(level, player, new Region(dimension, FLIP, FLIP),
                        new Region(dimension, FAR, FAR), Transform.IDENTITY, false, false),
                "Could not move the wireless node separately");
        checkMovedNode(level, FLIP, FAR, Set.of());
        checkDeveloper(level, finalMain, Direction.WEST, 12_345, null);
        check(!WirelessManager.getAvailableNodes(level, finalMain).contains(NODE_NAME),
                "Out-of-range developer still sees the node");

        var area = original.box().minmax(rotated.box()).minmax(mirrored.box()).inflate(1);
        var developer = Blocks.ABILITY_DEVELOPER.get().asItem();
        check(drops(level, area, developer) == 0, "Area teleport dropped a developer");
        breakSubject(player, finalMain.east(2).above());
        checkEmpty(level, mirrored);
        checkDeveloper(level, otherMain, Direction.WEST, 54_321, null);
        check(level.getBlockState(main).is(GOLD_BLOCK), "Breaking a subject also removed the original site");
        var count = drops(level, area, developer);
        check(count == 1, "Survival break yielded " + count + " developers");
    }

    private static void checkWindGenerator(ServerPlayer player) {
        var level = player.level();
        var from = new BlockPos(-12, 100, -2);
        var to = new BlockPos(-3, 100, -2);
        var source = new Region(level.dimension(), from, from.above());
        var destination = new Region(level.dimension(), to, to.above());
        var block = Blocks.WIND_GEN_BASE.get();
        placeMachine(player, block, from, Direction.NORTH);
        var generator = (WindGenBaseBlockEntity) level.getBlockEntity(from);
        var item = Items.AMETHYST_SHARD;
        int count = 7;
        generator.setItem(0, new ItemStack(item, count));
        check(generator.getItem(0).getCount() == count && block.getMainBlockEntity(level, from.above()) == generator,
                "Incomplete wind generator fixture");
        check(AreaTeleportStart.Server.move(level, player, source, destination, Transform.IDENTITY, false, false),
                "Could not move a wind generator with inventory");
        checkEmpty(level, source);
        check(level.getBlockEntity(to) instanceof WindGenBaseBlockEntity moved && moved.isMain()
                        && block.getMainBlockEntity(level, to.above()) == moved
                        && moved.getItem(0).is(item) && moved.getItem(0).getCount() == count,
                "Wind generator lost its inventory or upper part");
        var oldSite = source.box().inflate(1);
        var newSite = destination.box().inflate(1);
        check(drops(level, oldSite, item) == 0 && drops(level, newSite, item) == 0,
                "Wind generator dropped inventory during teleport");
        breakSubject(player, to.above());
        checkEmpty(level, destination);
        check(drops(level, oldSite, item) == 0 && drops(level, newSite, item) == count
                        && drops(level, newSite, block.asItem()) == 1,
                "Survival break did not drop exactly one wind generator and its inventory");
    }

    private static void checkBoundTower(ServerPlayer player) {
        var level = player.level();
        var dimension = level.dimension();
        var registry = MisakaRelayRegistry.get(level.getServer());
        var pos = new BlockPos(-12, 100, -11);
        var marker = pos.east(6);
        var source = new Region(dimension, pos, pos);
        var destination = new Region(dimension, marker, marker);
        var block = Blocks.ENERGY_LASER_TOWER.get();
        placeMachine(player, block, pos, Direction.NORTH);
        var tower = (EnergyLaserTowerBlockEntity) level.getBlockEntity(pos);
        var satellite = UUID.randomUUID();
        var entry = new MisakaRelayEntry(satellite, UUID.randomUUID(), dimension, false,
                pos, dimension, pos.south(2), null, MisakaRelayEntry.Phase.ORBIT);
        registry.testingPutOrbit(entry);
        try {
            check(!AreaTeleportStart.Server.move(level, player, source, destination, Transform.IDENTITY, false, false),
                    "Moved a bound laser tower");
            checkEmpty(level, destination);
            level.setBlock(marker, GOLD_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
            check(!AreaTeleportStart.Server.move(level, player, destination, source, Transform.IDENTITY, false, false),
                    "Overwrote a bound laser tower");
            check(level.getBlockEntity(pos) == tower && level.getBlockState(marker).is(GOLD_BLOCK)
                            && entry.laserBound && pos.equals(entry.laserPos)
                            && satellite.equals(registry.laserBoundSatellite(dimension, pos))
                            && registry.laserBoundSatellite(dimension, marker) == null,
                    "Rejected laser move changed blocks or the satellite binding");
        } finally {
            registry.completeCrash(level.getServer(), satellite);
        }
        check(AreaTeleportStart.Server.move(level, player, source, destination, Transform.IDENTITY, false, false)
                        && level.getBlockState(marker).is(block) && level.isEmptyBlock(pos),
                "Unbound laser tower remained immovable");
    }

    private static void checkPartialSelections(ServerPlayer player, BlockPos main) {
        var level = player.level();
        var marker = FAR.west(3);
        level.setBlock(marker, GOLD_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
        var single = new Region(level.dimension(), marker, marker.above(2));
        var front = new Region(level.dimension(), main, main.above(2));
        var back = new Region(level.dimension(), main.south(2), main.south(2).above(2));
        check(!AreaTeleportStart.Server.move(level, player, front, single, Transform.IDENTITY, false, false),
                "Moved an incomplete developer from the source");
        check(!AreaTeleportStart.Server.move(level, player, single, back, Transform.IDENTITY, false, false),
                "Overwrote part of a developer at the destination");
        check(!AreaTeleportStart.Server.move(level, player, single, back, Transform.IDENTITY, true, false),
                "Swapped part of a developer at the destination");
        check(level.getBlockState(marker).is(GOLD_BLOCK), "Rejected move modified the marker");
    }

    private static void placeDeveloper(ServerPlayer player, BlockPos main, Direction facing, int energy) {
        placeMachine(player, Blocks.ABILITY_DEVELOPER.get(), main, facing);
        ((AbilityDeveloperBlockEntity) player.level().getBlockEntity(main)).setEnergyStored(energy);
    }

    private static void placeMachine(ServerPlayer player, MultiBlock block, BlockPos main, Direction facing) {
        var level = player.level();
        var state = block.defaultBlockState().setValue(MultiBlock.TYPE, MultiBlock.MultiBlockType.MAIN)
                .setValue(BlockStateProperties.HORIZONTAL_FACING, facing);
        level.setBlock(main, state, Block.UPDATE_CLIENTS);
        block.setPlacedBy(level, main, state, player, ItemStack.EMPTY);
    }

    private static void checkDeveloper(ServerLevel level, BlockPos main, Direction facing, int energy,
                                       @Nullable BlockPos node) {
        var block = Blocks.ABILITY_DEVELOPER.get();
        var root = level.getBlockEntity(main);
        var parts = MultiBlock.getRotatedSubjectBlocks(main, facing, block.getSubBlocks());
        parts.add(main);
        for (var pos : parts) {
            check(level.getBlockEntity(pos) instanceof AbilityDeveloperBlockEntity part
                            && part.getBlockPos().equals(pos) && main.equals(part.mainPos)
                            && part.isMain() == main.equals(pos) && block.getMainBlockEntity(level, pos) == root
                            && part.getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING) == facing
                            && part.getEnergyStored() == energy && Objects.equals(part.getConnectedNodePosition(), node),
                    "Developer part at " + pos + " lost main " + main + ", facing, energy or connection");
        }
    }

    private static void checkMovedNode(ServerLevel level, BlockPos from, BlockPos to, Set<BlockPos> users) {
        var data = WirelessNetworkData.get(level);
        var config = data.getNodeConfig(to);
        check(level.isEmptyBlock(from) && level.getBlockEntity(from) == null && data.getNodeConfig(from) == null
                        && !WirelessManager.getAvailableNodes(level, from.east()).contains(NODE_NAME),
                "Node or its range remained at " + from);
        check(level.getBlockEntity(to) instanceof WirelessNodeBlockEntity node && to.equals(node.getBlockPos())
                        && to.equals(data.findNodePositionByName(NODE_NAME)) && config != null && config.radius == 5
                        && config.connectedUsers.keySet().equals(users)
                        && WirelessManager.getAvailableNodes(level, to.east()).contains(NODE_NAME),
                "Node configuration, range or connected users did not follow to " + to);
    }

    private static void checkEmpty(ServerLevel level, Region region) {
        for (var pos : BlockPos.betweenClosed(region.min(), region.max())) {
            check(level.isEmptyBlock(pos) && level.getBlockEntity(pos) == null, "Device remnant at " + pos);
        }
    }

    private static void breakSubject(ServerPlayer player, BlockPos subject) {
        var mode = player.gameMode.getGameModeForPlayer();
        var flying = player.getAbilities().flying;
        var held = player.getMainHandItem();
        try {
            player.setGameMode(GameType.SURVIVAL);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NETHERITE_PICKAXE));
            check(player.gameMode.destroyBlock(subject), "Could not break machine subject at " + subject);
        } finally {
            player.setItemInHand(InteractionHand.MAIN_HAND, held);
            player.setGameMode(mode);
            player.getAbilities().flying = flying;
            player.onUpdateAbilities();
        }
    }

    private static int drops(ServerLevel level, AABB area, Item item) {
        return level.getEntitiesOfClass(ItemEntity.class, area, entity -> entity.getItem().is(item))
                .stream().mapToInt(entity -> entity.getItem().getCount()).sum();
    }

    private static void check(boolean valid, String detail) {
        if (!valid) throw new AssertionError(detail);
    }
}
