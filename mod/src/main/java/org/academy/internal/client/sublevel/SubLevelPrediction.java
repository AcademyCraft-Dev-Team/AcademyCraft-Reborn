package org.academy.internal.client.sublevel;

import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.client.structure.NativeStructureInputSync;
import org.academy.internal.client.structure.StructureInput;
import org.academy.internal.common.network.SubLevelInteractPacket;
import org.academy.internal.common.sublevel.SubLevelInteractionSpace;

import java.util.HashMap;
import java.util.Map;

public final class SubLevelPrediction extends SubLevelInteractionSpace {
    private final SubLevelClientState.Hit hit;
    private final Map<BlockPos, BlockState> writes = new HashMap<>();

    public SubLevelPrediction(StructureInput input, SubLevelClientState.Hit hit) {
        super(input.player(), input.level(), hit.pose(),
                BlockPos.containing(hit.pose().localToWorldPoint(Vec3.atCenterOf(hit.localPosition()))).subtract(hit.localPosition()));
        this.hit = hit;
    }

    public BlockState read(BlockPos position) {
        var state = writes.get(position);
        return state != null ? state : hit.view().getBlockState(position.subtract(origin));
    }

    public boolean write(BlockPos position, BlockState state) {
        if (read(position) == state || level.isOutsideBuildHeight(position)) return false;
        writes.put(position.immutable(), state);
        return true;
    }

    public BlockPos position() {
        return origin.offset(hit.localPosition());
    }

    public BlockHitResult blockHit() {
        return new BlockHitResult(hit.localPoint().add(Vec3.atLowerCornerOf(origin)), hit.face(), position(), hit.inside());
    }

    public InteractionResult predict(MultiPlayerGameMode mode, InteractionHand hand) {
        return call(() -> mode.performUseItemOn((LocalPlayer) player, hand, blockHit()));
    }

    public static final class Target extends BlockHitResult {
        private final StructureInput input;
        private final SubLevelClientState.Hit hit;
        private boolean synchronizedInput;

        public Target(StructureInput input, SubLevelClientState.Hit hit) {
            super(hit.worldPoint(), hit.face(), BlockPos.containing(hit.worldPoint()), hit.inside());
            this.input = input;
            this.hit = hit;
        }

        public InteractionResult use(InteractionHand hand) {
            if (!input.current() || !SubLevelClientState.current(input.level(), hit)) return InteractionResult.FAIL;
            if (!synchronizedInput) {
                if (!NativeStructureInputSync.send(input.client())) return InteractionResult.FAIL;
                synchronizedInput = true;
            }
            var prediction = new SubLevelPrediction(input, hit);
            var result = prediction.predict(input.gameMode(), hand);
            if (!input.current()) return InteractionResult.FAIL;
            SubLevelInteractPacket.send(new SubLevelInteractPacket(hit.id(), hit.localPosition(),
                    hit.face(), hit.localPoint(), hand, SubLevelInteractPacket.Action.USE, hit.version()));
            return result;
        }
    }
}
