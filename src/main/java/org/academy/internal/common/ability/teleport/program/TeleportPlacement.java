package org.academy.internal.common.ability.teleport.program;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;
import org.academy.api.common.ability.program.ProgramDirection;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

/** A simulated view at an exact destination, independent of the caster's world and selected slot. */
public final class TeleportPlacement extends BlockPlaceContext {
    private final ServerLevel level;
    private final ServerPlayer player;
    private final @Nullable ProgramDirection direction;
    private List<BlockSnapshot> changes = List.of();

    TeleportPlacement(ServerLevel level, ServerPlayer player, ItemStack stack, BlockPos target,
                      @Nullable ProgramDirection direction) {
        super(level, player, InteractionHand.MAIN_HAND, stack.copy(), hit(target, player, direction));
        this.level = level;
        this.player = player;
        this.direction = direction;
        // The transaction clears an occupied destination. Never redirect to an adjacent cell.
        replaceClicked = true;
    }

    private static BlockHitResult hit(BlockPos target, ServerPlayer player, @Nullable ProgramDirection direction) {
        var look = direction == null ? player.getLookAngle() : new Vec3(direction.x(), direction.y(), direction.z());
        var face = Direction.getApproximateNearest(look).getOpposite();
        var point = Vec3.atCenterOf(target).relative(face.getOpposite(), .5);
        if (face.getAxis().isHorizontal()) point = point.add(0, look.y > 0 ? .25 : -.25, 0);
        return new BlockHitResult(point, face, target, false);
    }

    @Override public float getRotation() {
        return direction == null || direction.x() == 0 && direction.z() == 0
                ? super.getRotation() : ServerTeleportProgramRuntime.rotationYaw(direction);
    }

    @Override public @NonNull Direction getHorizontalDirection() {
        return Direction.fromYRot(getRotation());
    }

    @Override public @NonNull Direction getNearestLookingVerticalDirection() {
        if (direction == null) return super.getNearestLookingVerticalDirection();
        return direction.y() > 0 ? Direction.UP : Direction.DOWN;
    }

    @Override public @NonNull Direction getNearestLookingDirection() {
        return getClickedFace().getOpposite();
    }

    @Override public Direction @NonNull [] getNearestLookingDirections() {
        if (direction == null) return super.getNearestLookingDirections();
        var look = new Vec3(direction.x(), direction.y(), direction.z());
        var order = Direction.values();
        Arrays.sort(order, Comparator.comparingDouble(d -> -look.dot(d.getUnitVec3())));
        return order;
    }

    @Override public boolean replacingClickedOnBlock() {
        // Horizontal hits simulate clicking the supporting side (notably for trapdoors).
        return getClickedFace().getAxis().isVertical();
    }

    boolean keepDestination(BlockState state) {
        return state.is(Blocks.WATER) || state.is(((BlockItem) getItemInHand().getItem()).getBlock())
                && state.canBeReplaced(this);
    }

    void place(BlockItem item, Consumer<BlockPos> checkPosition) {
        var updated = item.updatePlacementContext(this);
        if (updated == null || !updated.getClickedPos().equals(getClickedPos())) {
            throw new IllegalArgumentException("Placement would miss the teleport destination");
        }
        // Keep secondary writes (doors, beds, etc.) reversible until CP settlement succeeds.
        boolean outer = level.captureBlockSnapshots;
        int first = level.capturedBlockSnapshots.size();
        level.captureBlockSnapshots = true;
        try {
            if (!item.place(this).consumesAction()) throw new IllegalArgumentException("Invalid teleported placement");
        } finally {
            level.captureBlockSnapshots = outer;
            var captured = level.capturedBlockSnapshots.subList(first, level.capturedBlockSnapshots.size());
            changes = List.copyOf(captured);
            captured.clear();
        }
        if (changes.stream().noneMatch(change -> change.getPos().equals(getClickedPos()))) {
            throw new IllegalArgumentException("Missing teleported block");
        }
        for (var change : changes) checkPosition.accept(change.getPos());
        if (!outer && (changes.size() == 1 ? EventHooks.onBlockPlace(player, changes.getFirst(), getClickedFace())
                : EventHooks.onMultiBlockPlace(player, changes, getClickedFace()))) {
            throw new IllegalArgumentException("Teleported placement was denied");
        }
    }

    void commit() {
        if (level.captureBlockSnapshots) {
            level.capturedBlockSnapshots.addAll(changes);
            return;
        }
        for (var change : changes) {
            var pos = change.getPos();
            var state = change.getCurrentState();
            state.onPlace(level, pos, change.getState(), false);
            level.markAndNotifyBlock(pos, level.getChunkAt(pos), change.getState(), state, change.getFlags(), 512);
        }
    }

    void rollback() {
        boolean capture = level.captureBlockSnapshots;
        boolean restoring = level.restoringBlockSnapshots;
        level.captureBlockSnapshots = false;
        level.restoringBlockSnapshots = true;
        try {
            for (var change : changes.reversed()) change.restore(change.getFlags() | Block.UPDATE_CLIENTS);
        } finally {
            level.restoringBlockSnapshots = restoring;
            level.captureBlockSnapshots = capture;
        }
    }
}
