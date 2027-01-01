package org.academy.internal.client.validation;

import io.netty.buffer.Unpooled;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.academy.AcademyCraft;
import org.academy.api.common.structure.StructureInteractionController;
import org.academy.api.common.structure.StructurePose;
import org.academy.api.server.ability.meltdowner.BeamMeltEffects;
import org.academy.internal.client.renderer.entity.state.NativeStructureProjectionRenderState;
import org.academy.internal.client.sublevel.SubLevelClientState;
import org.academy.internal.common.erosion.ErodedBlocks;
import org.academy.internal.common.network.SubLevelStatePacket;
import org.academy.internal.common.structure.NativeStructureCollisionBoxes;
import org.academy.internal.common.structure.transaction.StructureCellPayload;
import org.academy.internal.common.sublevel.*;
import org.academy.nativebridge.physics.PhysicsPose;
import org.academy.nativebridge.physics.PhysicsQuaternion;
import org.academy.nativebridge.physics.PhysicsVector;
import org.joml.Quaterniond;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

final class StructureErosionChecks {
    private StructureErosionChecks() {
    }

    static void verify(ClientLevel level) {
        var mc = Minecraft.getInstance();
        var server = Objects.requireNonNull(mc.getSingleplayerServer());
        var playerId = Objects.requireNonNull(mc.player).getUUID();
        var packet = server.submit(() -> exercise(Objects.requireNonNull(server.getPlayerList().getPlayer(playerId)))).join();
        var view = packet.view();
        var render = new NativeStructureProjectionRenderState();
        render.updateBlocks(view, level, packet.pose(), ignored -> 0);
        require(render.unbatchedBlocks.size() == 1, "Eroded model was cached as a solid cube");
        var input = render.unbatchedBlocks.getFirst().renderState();
        var model = mc.getModelManager().getBlockStateModelSet().get(input.blockState);
        var parts = new ArrayList<BlockStateModelPart>();
        model.collectParts(input, BlockPos.ZERO, input.blockState, RandomSource.create(7), parts);
        require(parts.stream().mapToInt(part -> part.getQuads(null).size()).sum() > 6, "Missing bore walls");
        verifyView(packet);
        verifyClientPick(level, packet);
        measureProjectionBounds();
        StructureInteractionChecks.verify(level);
        AcademyCraft.LOGGER.info("STRUCTURE_EROSION_PASSED remaining={} boxes={} parts={}",
                Objects.requireNonNull(view.erosionAt(BlockPos.ZERO)).solid().count(), packet.boxes().size(), parts.size());
    }

    private static void verifyClientPick(ClientLevel level, SubLevelStatePacket packet) {
        var pose = packet.pose();
        var start = pose.localToWorldPoint(new Vec3(-1, .5, .5));
        var end = pose.localToWorldPoint(new Vec3(2, .5, .5));
        var offset = pose.localToWorldDirection(new Vec3(0, .35, 0));
        try {
            SubLevelClientState.accept(packet);
            require(SubLevelClientState.raycast(level, start, end) == null, "Client selected empty bore");
            var edge = SubLevelClientState.raycast(level, start.add(offset), end.add(offset));
            require(edge != null && edge.id().equals(packet.id()) && edge.face() == Direction.WEST
                    && edge.localPoint().distanceToSqr(new Vec3(0, .85, .5)) < 1.0e-8, "Client lost local hit");
        } finally {
            SubLevelClientState.accept(new SubLevelStatePacket(packet.dimension(), packet.id(), packet.plot(),
                    pose, List.of(), packet.view(), true, false));
        }
    }

    private static void measureProjectionBounds() {
        var boxes = new ArrayList<AABB>();
        for (var pos : BlockPos.betweenClosed(0, 0, 0, 7, 7, 7)) boxes.add(new AABB(pos));
        var bounds = new AABB(0, 0, 0, 8, 8, 8);
        long previous = 0, projected = 0;
        for (int i = -16; i < 64; i++) {
            var pose = new StructurePose(Vec3.ZERO, new Quaterniond().rotationY(i * .025));
            long start = System.nanoTime();
            var expanded = NativeStructureCollisionBoxes.union(NativeStructureCollisionBoxes.worldBoxes(boxes, pose), Vec3.ZERO);
            long split = System.nanoTime();
            var current = NativeStructureCollisionBoxes.transformBox(bounds, pose);
            long end = System.nanoTime();
            require(current.inflate(1.0e-7).contains(new Vec3(expanded.minX, expanded.minY, expanded.minZ))
                    && current.inflate(1.0e-7).contains(new Vec3(expanded.maxX, expanded.maxY, expanded.maxZ)), "Projection bounds lost geometry");
            if (i >= 0) {
                previous += split - start;
                projected += end - split;
            }
        }
        AcademyCraft.LOGGER.info("STRUCTURE_BOUNDS_SAMPLE cells=512 poses=64 previous_ns={} projected_ns={}", previous, projected);
    }

    private static SubLevelStatePacket exercise(ServerPlayer player) {
        var host = player.level();
        var runtime = SubLevelServer.runtime(host).orElseThrow();
        var storage = runtime.storage();
        var lease = storage.allocate().orElseThrow();
        var id = SubLevelId.random();
        var pos = storage.worldPosition(lease.plot(), BlockPos.ZERO);
        var origin = player.getEyePosition().add(-0.5, 2.5, 0.5);
        try {
            var bounds = new AABB(BlockPos.ZERO);
            var stone = Blocks.STONE.defaultBlockState();
            storage.setBlock(lease.plot(), BlockPos.ZERO, stone, Block.UPDATE_ALL);
            var geometry = PlotGeometry.capture(storage, lease.plot(), bounds);
            var body = runtime.createInLease(id, lease, bounds, new PhysicsPose(
                    new PhysicsVector(origin.x, origin.y, origin.z),
                    new PhysicsQuaternion(0, Math.sqrt(.5), 0, Math.sqrt(.5))), geometry.boxes());
            var pose = body.pose();
            var from = pose.localToWorldPoint(new Vec3(-1, .5, .5));
            var to = pose.localToWorldPoint(new Vec3(2, .5, .5));
            var hit = SubLevelQueries.raycast(host, from, to, ClipContext.Block.OUTLINE).orElseThrow();
            require(hit.localFace() == Direction.WEST, "Rotated structure returned a world face");
            var eyeHit = SubLevelQueries.raycast(host, player.getEyePosition(),
                    pose.localToWorldPoint(new Vec3(.5, .5, .5)), ClipContext.Block.OUTLINE).orElseThrow();
            var controller = SubLevelEnhancementBootstrap.INTERACTIONS;
            var request = controller.nextRequestId();
            boolean creative = player.getAbilities().instabuild;
            player.getAbilities().instabuild = false;
            try {
                var receipt = controller.mine(player, new StructureInteractionController.MiningRequest(request,
                        StructureInteractionController.MiningAction.START, eyeHit));
                require(receipt.status() == StructureInteractionController.MiningStatus.STARTED, "Mining rejected " + receipt);
                controller.mine(player, new StructureInteractionController.MiningRequest(request,
                        StructureInteractionController.MiningAction.ABORT, null));
            } finally {
                player.getAbilities().instabuild = creative;
            }
            BeamMeltEffects.perforate(host, player, from, to, .125f, 2);
            var cell = ErodedBlocks.at(storage.level(), pos);
            require(cell != null && cell.solid().count() < 4096 && storage.level().getBlockState(pos) == stone,
                    "Rotated beam did not leave a partial cell");
            require(SubLevelQueries.raycast(host, from, to, ClipContext.Block.COLLIDER).isEmpty(), "Hole still blocks shots");
            require(runtime.localCollisionBoxes(id).stream().noneMatch(box -> box.contains(.5, .5, .5)),
                    "Rigid body still fills hole");
            var image = StructureCellPayload.read(storage.level(), pos);
            var decoded = StructureCellPayload.decode(host, StructureCellPayload.encode(host, image));
            require(image.equals(decoded) && image.erosion().isPresent(), "Lost erosion in structure transfer");
            var rotated = StructureCellPayload.rotate(decoded, Rotation.CLOCKWISE_90);
            require(StructureCellPayload.rotate(rotated, Rotation.COUNTERCLOCKWISE_90).equals(image),
                    "Restoration lost rotated material");
            var target = Objects.requireNonNull(EntityTypes.COW.create(host, EntitySpawnReason.COMMAND));
            target.setPos(origin);
            var center = target.getBoundingBox().getCenter();
            var a = center.add(-2, 0, 0);
            var b = center.add(2, 0, 0);
            BeamMeltEffects.meltHit(host, target, a, b, .125f);
            require(!BeamMeltEffects.contacts(target, a, b, .125f), "Entity bore still registers as material");
            var packet = new SubLevelStatePacket(host.dimension().identifier(), id, body.plot(), pose,
                    runtime.localCollisionBoxes(id), runtime.view(id), false, true);
            var placement = SubLevelQueries.raycast(host, player.getEyePosition(),
                    pose.localToWorldPoint(new Vec3(.18, .1, .18)), ClipContext.Block.OUTLINE).orElseThrow();
            var hand = InteractionHand.OFF_HAND;
            var saved = player.getItemInHand(hand);
            try {
                player.setItemInHand(hand, new ItemStack(Blocks.STONE));
                var placed = controller.place(player, new StructureInteractionController.ActionRequest(
                        controller.nextRequestId(), placement, hand));
                require(placed.status() == StructureInteractionController.ActionStatus.APPLIED
                                && storage.blockState(body.plot(), BlockPos.ZERO.relative(placement.localFace())) == stone,
                        "Offhand placement missed the selected face " + placed);
                require(runtime.view(id).erosionAt(BlockPos.ZERO) != null, "Placement filled the neighboring bore");
            } finally {
                player.setItemInHand(hand, saved);
            }
            var bytes = Unpooled.buffer();
            try {
                SubLevelStatePacket.CODEC.encode(bytes, packet);
                return SubLevelStatePacket.CODEC.decode(bytes);
            } finally {
                bytes.release();
            }
        } finally {
            storage.setBlock(lease.plot(), BlockPos.ZERO.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            storage.setBlock(lease.plot(), BlockPos.ZERO, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            if (!runtime.remove(id)) storage.release(lease);
        }
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static void verifyView(SubLevelStatePacket packet) {
        var view = packet.view();
        require(view.erosionAt(BlockPos.ZERO) != null && !view.solid(), "Missing network material");
        var from = new Vec3(-1, .5, .5);
        var to = new Vec3(2, .5, .5);
        require(view.clip(new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE,
                CollisionContext.empty())).getType() == HitResult.Type.MISS, "Outline closes the hole");
        var offset = new Vec3(0, .35, 0);
        var edge = view.clip(new ClipContext(from.add(offset), to.add(offset), ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, CollisionContext.empty()));
        require(edge.getType() == HitResult.Type.BLOCK && edge.getDirection() == Direction.WEST,
                "Remaining rim cannot be selected");
    }
}
