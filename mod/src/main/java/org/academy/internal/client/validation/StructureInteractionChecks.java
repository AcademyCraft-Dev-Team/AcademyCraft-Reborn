package org.academy.internal.client.validation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.structure.StructureHit;
import org.academy.api.common.structure.StructureInteractionController.*;
import org.academy.api.common.structure.StructurePose;
import org.academy.internal.client.structure.StructureInput;
import org.academy.internal.client.sublevel.SubLevelClientState;
import org.academy.internal.client.sublevel.SubLevelPrediction;
import org.academy.internal.common.network.SubLevelViewVersion;
import org.academy.internal.common.structure.space.NativeStructureView;
import org.academy.internal.common.sublevel.*;
import org.academy.nativebridge.physics.PhysicsPose;
import org.academy.nativebridge.physics.PhysicsQuaternion;
import org.academy.nativebridge.physics.PhysicsVector;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

final class StructureInteractionChecks {
    private static final InteractionHand MAIN = InteractionHand.MAIN_HAND;
    private static final InteractionHand OFF = InteractionHand.OFF_HAND;
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final SubLevelInteractionController CONTROLLER = SubLevelEnhancementBootstrap.INTERACTIONS;

    private StructureInteractionChecks() {
    }

    static void verify(ClientLevel level) {
        var mc = Minecraft.getInstance();
        var input = Objects.requireNonNull(StructureInput.capture(mc));
        var server = Objects.requireNonNull(mc.getSingleplayerServer());
        var uuid = input.player().getUUID();
        server.submit(() -> verifyServer(Objects.requireNonNull(server.getPlayerList().getPlayer(uuid)))).join();
        verifyPrediction(input, level);
    }

    private static void verifyPrediction(StructureInput input, ClientLevel level) {
        var player = input.player();
        var pos = player.blockPosition().above(4);
        var previous = level.getBlockState(pos);
        var saved = player.getOffhandItem();
        var infinite = player.getAbilities().instabuild;
        var state = Blocks.STONE.defaultBlockState();
        var view = new NativeStructureView(List.of(new NativeStructureView.Cell(BlockPos.ZERO, state)));
        var point = new Vec3(.5, 0, .5);
        var pose = StructurePose.fromYawAroundPivot(Vec3.atLowerCornerOf(pos), 90, Vec3.atCenterOf(BlockPos.ZERO));
        var hit = new SubLevelClientState.Hit(SubLevelId.random(), BlockPos.ZERO, Direction.DOWN,
                pose.localToWorldPoint(point), point, false, pose, view, SubLevelViewVersion.EMPTY);
        var prediction = new SubLevelPrediction(input, hit);
        require(prediction.position().equals(pos), "Control and prediction use different anchors");
        var events = new int[2];
        Consumer<PlayerInteractEvent.RightClickBlock> listener = event -> {
            if (event.getEntity() == player && event.getPos().equals(pos)) {
                require(event.getLevel().getBlockState(pos) == state, "Client event read host air");
                events[SubLevelInteractionSpace.current() == null ? 0 : 1]++;
            }
        };
        var below = level.getBlockState(pos.below());
        NeoForge.EVENT_BUS.addListener(listener);
        try {
            player.getAbilities().instabuild = false;
            require(level.setBlock(pos, state, FLAGS) && level.getBlockState(pos) == state, "Vanilla control setup failed");
            player.setItemInHand(OFF, new ItemStack(Items.STONE, 3));
            var vanilla = input.gameMode().performUseItemOn(player, OFF, prediction.blockHit());
            var count = player.getOffhandItem().getCount();
            var placed = level.getBlockState(pos.below());
            level.setBlock(pos.below(), below, FLAGS);
            level.setBlock(pos, previous, FLAGS);
            player.setItemInHand(OFF, new ItemStack(Items.STONE, 3));
            var projected = prediction.predict(input.gameMode(), OFF);
            require(vanilla instanceof InteractionResult.Success normal && projected instanceof InteractionResult.Success physical
                    && normal.swingSource() == physical.swingSource() && normal.wasItemInteraction() == physical.wasItemInteraction()
                    && ItemStack.matches(Objects.requireNonNullElse(normal.heldItemTransformedTo(), ItemStack.EMPTY),
                    Objects.requireNonNullElse(physical.heldItemTransformedTo(), ItemStack.EMPTY)) && count == 2
                    && player.getOffhandItem().getCount() == count && placed == state
                    && prediction.read(pos.below()) == placed, "Prediction differs from vanilla " + vanilla + "/" + projected
                    + " counts=" + count + "/" + player.getOffhandItem().getCount() + " states=" + placed + "/"
                    + prediction.read(pos.below()) + " old=" + below + " pos=" + pos + " hit=" + prediction.position());
            require(level.getBlockState(pos.below()) == below && level.getBlockState(pos) == previous
                    && SubLevelInteractionSpace.current() == null, "Prediction leaked into terrain");
            require(events[0] == 1 && events[1] == 1, "Duplicated client events");
            AcademyCraft.LOGGER.info("STRUCTURE_PREDICTION_PASSED events={}/{} remaining={} result={}",
                    events[0], events[1], count, projected);
        } finally {
            NeoForge.EVENT_BUS.unregister(listener);
            player.getAbilities().instabuild = infinite;
            player.setItemInHand(OFF, saved);
            level.setBlock(pos.below(), below, FLAGS);
            level.setBlock(pos, previous, FLAGS);
        }
    }

    private static void verifyServer(ServerPlayer player) {
        var host = player.level();
        var runtime = SubLevelServer.runtime(host).orElseThrow();
        var storage = runtime.storage();
        var level = storage.level();
        var lease = storage.allocate().orElseThrow();
        var id = SubLevelId.random();
        var plot = lease.plot();
        var pos = storage.worldPosition(plot, BlockPos.ZERO);
        var control = player.blockPosition().offset(4, 4, 0);
        var oldControl = host.getBlockState(control);
        var oldBelow = host.getBlockState(control.below());
        var savedMain = player.getMainHandItem();
        var savedOff = player.getOffhandItem();
        var infinite = player.getAbilities().instabuild;
        var shifted = player.isShiftKeyDown();
        var counts = new int[4];
        Consumer<PlayerInteractEvent.RightClickBlock> right = event -> {
            if (event.getEntity() != player) return;
            if (event.getPos().equals(control)) counts[0]++;
            if (event.getPos().equals(pos)) {
                require(event.getLevel() == level, "Wrong event dimension");
                counts[1]++;
            }
        };
        Consumer<BlockEvent.EntityPlaceEvent> cancel = event -> {
            if (event.getLevel() == level && event.getPos().equals(pos.below())) {
                counts[2]++;
                event.setCanceled(true);
            }
        };
        Consumer<BreakBlockEvent> breaking = event -> {
            if (event.getPlayer() == player && event.getLevel() == level && event.getPos().equals(pos)) counts[3]++;
        };
        NeoForge.EVENT_BUS.addListener(right);
        NeoForge.EVENT_BUS.addListener(breaking);
        try {
            player.getAbilities().instabuild = false;
            player.setShiftKeyDown(false);
            player.setItemInHand(OFF, ItemStack.EMPTY);
            var bounds = new AABB(BlockPos.ZERO);
            var origin = player.getEyePosition().add(-.5, 2.5, .5);
            var log = Blocks.OAK_LOG.defaultBlockState();
            level.setBlock(pos, log, FLAGS);
            var body = runtime.createInLease(id, lease, bounds, new PhysicsPose(
                            new PhysicsVector(origin.x, origin.y, origin.z), new PhysicsQuaternion(0, Math.sqrt(.5), 0, Math.sqrt(.5))),
                    PlotGeometry.capture(storage, plot, bounds).boxes());
            host.setBlock(control, log, FLAGS);
            player.setItemInHand(MAIN, new ItemStack(Items.IRON_AXE));
            var reference = player.gameMode.useItemOn(player, host, player.getMainHandItem(), MAIN,
                    new BlockHitResult(Vec3.atBottomCenterOf(control), Direction.DOWN, control, false));
            int wear = player.getMainHandItem().getDamageValue();
            player.setItemInHand(MAIN, new ItemStack(Items.IRON_AXE));
            var oldHit = ray(player, body);
            var use = use(player, body, MAIN);
            var stale = CONTROLLER.use(player, new ActionRequest(CONTROLLER.nextRequestId(), oldHit, MAIN));
            require(stale.status() == ActionStatus.REJECTED, "Stale interaction ran twice");
            require(reference.consumesAction() && use.status() == ActionStatus.APPLIED
                    && level.getBlockState(pos).is(Blocks.STRIPPED_OAK_LOG)
                    && host.getBlockState(control) == level.getBlockState(pos)
                    && wear == 1 && player.getMainHandItem().getDamageValue() == wear
                    && counts[0] == 1 && counts[1] == 1, "Axe behavior differs " + use + " wear=" + wear);
            player.setItemInHand(MAIN, ItemStack.EMPTY);
            player.setItemInHand(OFF, new ItemStack(Items.STONE, 3));
            var view = runtime.view(id);
            NeoForge.EVENT_BUS.addListener(cancel);
            try {
                var rejected = use(player, body, OFF);
                require(rejected.status() == ActionStatus.REJECTED && counts[2] == 1 && level.getBlockState(pos.below()).isAir()
                        && player.getOffhandItem().getCount() == 3 && runtime.view(id) == view, "Rollback failed " + rejected);
            } finally {
                NeoForge.EVENT_BUS.unregister(cancel);
            }
            require(body.localBounds().equals(bounds), "Canceled placement expanded the plot");
            replace(runtime, body, Blocks.CRAFTING_TABLE.defaultBlockState());
            var menu = use(player, body, MAIN);
            require(menu.status() == ActionStatus.APPLIED && player.containerMenu instanceof CraftingMenu
                    && player.containerMenu.stillValid(player), "Crafting menu range failed " + menu);
            player.closeContainer();
            player.setShiftKeyDown(true);
            var placed = use(player, body, OFF);
            require(placed.status() == ActionStatus.APPLIED && player.getOffhandItem().getCount() == 2
                            && level.getBlockState(pos.below()).is(Blocks.STONE) && player.containerMenu == player.inventoryMenu,
                    "Sneak placement failed " + placed);
            player.setShiftKeyDown(false);
            level.setBlock(pos.below(), Blocks.AIR.defaultBlockState(), FLAGS);
            replace(runtime, body, Blocks.STONE.defaultBlockState());
            player.getAbilities().instabuild = true;
            var creative = use(player, body, OFF);
            require(creative.status() == ActionStatus.APPLIED && player.getOffhandItem().getCount() == 2
                    && level.getBlockState(pos.below()).is(Blocks.STONE), "Creative consumed an item");
            player.getAbilities().instabuild = false;
            level.setBlock(pos.below(), Blocks.AIR.defaultBlockState(), FLAGS);
            runtime.refreshGeometry(id);
            player.setItemInHand(OFF, ItemStack.EMPTY);
            player.setItemInHand(MAIN, new ItemStack(Items.IRON_PICKAXE));
            float delta = level.getBlockState(pos).getDestroyProgress(player, level, pos);
            var hit = ray(player, body);
            var request = CONTROLLER.nextRequestId();
            var start = CONTROLLER.mine(player, new MiningRequest(request, MiningAction.START, hit));
            require(start.status() == MiningStatus.STARTED, "Start rejected " + start);
            int ticks = 0;
            int[] messages = {0};
            for (; ticks < 80 && !level.getBlockState(pos).isAir(); ticks++) {
                if (ticks > 0 && ticks % 4 == 0)
                    CONTROLLER.mine(player, new MiningRequest(request, MiningAction.CONTINUE, hit));
                CONTROLLER.tick(host.getServer(), (recipient, actorId, receipt) -> messages[0]++);
            }
            require(level.getBlockState(pos).isAir() && player.getMainHandItem().getDamageValue() == 1
                    && counts[3] == 1 && ticks == (int) Math.ceil(1 / delta), "Mining diverged ticks=" + ticks + " delta=" + delta);
            AcademyCraft.LOGGER.info("STRUCTURE_INTERACTION_PASSED axe_wear={} rollback_events={} break_events={} ticks={} progress_messages={}",
                    wear, counts[2], counts[3], ticks, messages[0]);
        } finally {
            NeoForge.EVENT_BUS.unregister(right);
            NeoForge.EVENT_BUS.unregister(breaking);
            if (player.containerMenu != player.inventoryMenu) player.closeContainer();
            player.setShiftKeyDown(shifted);
            player.getAbilities().instabuild = infinite;
            player.setItemInHand(MAIN, savedMain);
            player.setItemInHand(OFF, savedOff);
            host.setBlock(control, oldControl, FLAGS);
            host.setBlock(control.below(), oldBelow, FLAGS);
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), FLAGS);
            level.setBlock(pos.below(), Blocks.AIR.defaultBlockState(), FLAGS);
            if (!runtime.remove(id)) storage.release(lease);
        }
    }

    private static void replace(SubLevelRuntime runtime, SubLevel body, BlockState state) {
        runtime.storage().setBlock(body.plot(), BlockPos.ZERO, state, FLAGS);
        runtime.refreshGeometry(body.id());
    }

    private static ActionReceipt use(ServerPlayer player, SubLevel body, InteractionHand hand) {
        return CONTROLLER.use(player, new ActionRequest(CONTROLLER.nextRequestId(), ray(player, body), hand));
    }

    private static StructureHit ray(ServerPlayer player, SubLevel body) {
        var hit = SubLevelQueries.raycast(player.level(), player.getEyePosition(), body.worldCenter(), ClipContext.Block.OUTLINE).orElseThrow();
        require(hit.localFace() == Direction.DOWN, "Unexpected face " + hit);
        return hit;
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }
}
