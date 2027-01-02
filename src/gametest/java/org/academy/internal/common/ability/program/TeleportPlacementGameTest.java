package org.academy.internal.common.ability.program;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInstance;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.api.common.data.AbilityData;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.teleport.program.ServerTeleportProgramRuntime;
import org.academy.internal.common.ability.teleport.program.TeleportProgramNodeCatalog;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class TeleportPlacementGameTest extends GameTestInstance {
    private static final Identifier ID = AcademyCraft.academy("precision_teleport_placement");
    private static final MapCodec<TeleportPlacementGameTest> CODEC =
            TestData.CODEC.xmap(TeleportPlacementGameTest::new, TeleportPlacementGameTest::info);
    private static final ProgramDirection EAST = new ProgramDirection(1, 0, 0);

    private TeleportPlacementGameTest(TestData<Holder<TestEnvironmentDefinition<?>>> info) {
        super(info);
    }

    @SubscribeEvent
    public static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, ID, () -> CODEC);
    }

    @SubscribeEvent
    public static void registerTest(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(ID, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(ID, new TeleportPlacementGameTest(new TestData<>(environment,
                Identifier.withDefaultNamespace("empty"), 100, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
    }

    @Override public @NonNull MapCodec<? extends GameTestInstance> codec() { return CODEC; }
    @Override protected @NonNull MutableComponent typeDescription() { return Component.literal("Teleport block placement"); }

    @Override
    public void run(GameTestHelper helper) {
        var level = helper.getLevel();
        var target = helper.absolutePos(new BlockPos(5, 3, 5));
        level.setBlockAndUpdate(target.below(), Blocks.STONE.defaultBlockState());
        try (var peer = CapturedProgramPlayer.create(level, UUID.randomUUID(), "teleport-place",
                Vec3.atBottomCenterOf(target.west(3)))) {
            verify(peer.player(), target);
        } catch (Exception failure) {
            throw new IllegalStateException("Teleport placement regression", failure);
        }
        helper.succeed();
    }

    private static void verify(ServerPlayer player, BlockPos target) throws Exception {
        var system = AbilitySystemServer.getSystem(player);
        var id = player.getUUID();
        system.setPlayerAbilityCategory(id, AbilityCategories.TELEPORT.get());
        system.setPlayerLevel(id, 5);
        system.setPlayerStatus(id, AbilityData.Status.NORMAL);
        system.setPlayerBaseMaxCP(id, 10_000);
        system.setPlayerAvailableCP(id, 10_000);
        var skill = Skills.SELF_TELEPORT.get();
        system.addPlayerSkill(player, skill.getKeyString());
        if (!skill.isEnabled(player)) system.toggleSkill(id, skill.getKeyString());
        var level = player.level();
        player.setGameMode(GameType.SURVIVAL);
        player.setYRot(90);
        player.setXRot(0);
        var stairs = place(player, target, Blocks.OAK_STAIRS, null);
        check(stairs.getValue(BlockStateProperties.HORIZONTAL_FACING) == Direction.WEST, "Missing player yaw");
        level.setBlockAndUpdate(target, Blocks.WATER.defaultBlockState());
        stairs = place(player, target, Blocks.OAK_STAIRS, new ProgramDirection(1, .25, 0));
        check(stairs.getValue(BlockStateProperties.HORIZONTAL_FACING) == Direction.EAST
                && stairs.getValue(BlockStateProperties.HALF) == Half.TOP
                && stairs.getValue(BlockStateProperties.WATERLOGGED), "Incorrect wet stairs: " + stairs);
        level.setBlockAndUpdate(target, Blocks.AIR.defaultBlockState());
        check(place(player, target, Blocks.OAK_LOG, EAST).getValue(BlockStateProperties.AXIS) == Direction.Axis.X,
                "Log axis ignored clicked face");
        level.setBlockAndUpdate(target, Blocks.AIR.defaultBlockState());
        check(place(player, target, Blocks.FURNACE, EAST).getValue(BlockStateProperties.HORIZONTAL_FACING) == Direction.WEST,
                "Furnace should face the simulated placer");
        level.setBlockAndUpdate(target, Blocks.OAK_SLAB.defaultBlockState());
        check(place(player, target, Blocks.OAK_SLAB, new ProgramDirection(0, -1, 0))
                .getValue(BlockStateProperties.SLAB_TYPE) == SlabType.DOUBLE, "Slabs did not merge");

        var cp = system.getPlayerAvailableCP(id);
        Consumer<BlockEvent.EntityMultiPlaceEvent> cancel = event -> {
            if (event.getEntity() == player) event.setCanceled(true);
        };
        NeoForge.EVENT_BUS.addListener(cancel);
        try {
            place(player, target, Blocks.OAK_DOOR, EAST);
            throw new AssertionError("Cancelled door was placed");
        } catch (IllegalArgumentException denied) {
            check(level.getBlockState(target).getValue(BlockStateProperties.SLAB_TYPE) == SlabType.DOUBLE
                    && level.isEmptyBlock(target.above()), "Door rollback changed the world");
            check(system.getPlayerAvailableCP(id) == cp && player.getInventory().getItem(8).getCount() == 2,
                    "Denied placement charged resources");
        } finally {
            NeoForge.EVENT_BUS.unregister(cancel);
        }
        check(level.getEntitiesOfClass(ItemEntity.class, new AABB(target).inflate(1)).isEmpty(), "Unexpected drops");
        level.setBlockAndUpdate(target, Blocks.AIR.defaultBlockState());
        var door = place(player, target, Blocks.OAK_DOOR, EAST);
        check(door.getValue(BlockStateProperties.HORIZONTAL_FACING) == Direction.EAST
                && level.getBlockState(target.above()).getValue(BlockStateProperties.DOUBLE_BLOCK_HALF)
                == DoubleBlockHalf.UPPER, "Door placement incomplete");
        check(player.getYRot() == 90 && player.getXRot() == 0, "Placement rotated the caster");
        var top = new BlockPos(target.getX(), level.getMaxY(), target.getZ());
        var original = level.getBlockState(top);
        try {
            player.snapTo(Vec3.atBottomCenterOf(top.west(3).below(3)));
            check(place(player, top, Blocks.STONE, EAST).is(Blocks.STONE), "Top layer placement rejected");
        } finally {
            level.setBlockAndUpdate(top, original);
        }
    }

    private static BlockState place(ServerPlayer player, BlockPos target, Block block,
                                    @Nullable ProgramDirection direction) throws Exception {
        var level = player.level();
        player.getInventory().setItem(8, new ItemStack(block, 2));
        var position = new ProgramBlockPosition(level.dimension().identifier(), target.getX(), target.getY(), target.getZ());
        new ServerTeleportProgramRuntime(player).teleportBlockOrItem(position, 9,
                TeleportProgramNodeCatalog.BlockItemTeleportMode.PLACE, false, 1, direction).apply();
        check(player.getInventory().getItem(8).getCount() == 1, "Expected exactly one consumed block");
        return level.getBlockState(target);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
