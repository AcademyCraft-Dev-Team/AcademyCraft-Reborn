package org.academy.internal.common.ability.teleport;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.academy.internal.common.world.level.block.MultiBlock;
import org.academy.internal.common.world.level.block.entity.EnergyLaserTowerBlockEntity;
import org.academy.internal.common.world.level.block.entity.MultiBlockEntity;
import org.academy.internal.server.world.level.storage.MisakaRelayRegistry;
import org.academy.internal.server.world.level.storage.WirelessRelocation;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** Validates the exact cells being moved (or overwritten) before either endpoint is touched. */
public final class TeleportDevices {
    private record Address(ServerLevel level, BlockPos pos) {}
    private record Part(MultiBlockEntity entity, @Nullable Address target, BlockState targetState) {}

    public static final class Refusal extends IllegalArgumentException {
        private Refusal(String key) {
            super(key);
        }
    }

    private final Map<Address, Part> parts = new HashMap<>();
    private final Map<Address, BlockPos> newRoots = new HashMap<>();
    private final WirelessRelocation wireless = new WirelessRelocation();

    public void include(ServerLevel from, BlockEntity entity, ServerLevel to, @Nullable BlockPos destination,
                        BlockState targetState) {
        if (entity instanceof MultiBlockEntity part) {
            var target = destination == null ? null : new Address(to, destination);
            parts.put(new Address(from, part.getBlockPos()), new Part(part, target, targetState));
        }
        wireless.include(from, entity, to, destination);
    }

    public void validate() {
        int covered = 0;
        for (var entry : parts.entrySet()) {
            var root = entry.getValue();
            if (!root.entity.isMain()) continue;
            var origin = entry.getKey();
            if (root.entity instanceof EnergyLaserTowerBlockEntity
                    && MisakaRelayRegistry.get(origin.level.getServer())
                    .laserBoundSatellite(origin.level.dimension(), origin.pos) != null) {
                throw new Refusal("teleport.reason.bound_laser");
            }
            var state = root.entity.getBlockState();
            var block = (MultiBlock) state.getBlock();
            var subjects = MultiBlock.getRotatedSubjectBlocks(origin.pos,
                    state.getValue(BlockStateProperties.HORIZONTAL_FACING), block.getSubBlocks());
            var expected = root.target == null ? null : MultiBlock.getRotatedSubjectBlocks(root.target.pos,
                    root.targetState.getValue(BlockStateProperties.HORIZONTAL_FACING), block.getSubBlocks());
            for (var pos : subjects) {
                var part = parts.get(new Address(origin.level, pos));
                if (part == null || part.entity.isMain() || !Objects.equals(origin.pos, part.entity.mainPos)
                        || !part.entity.getBlockState().is(block)
                        || part.entity.getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING)
                        != state.getValue(BlockStateProperties.HORIZONTAL_FACING)
                        || (root.target == null) != (part.target == null)) throw incomplete();
                if (part.target != null) {
                    if (part.target.level != root.target.level || !expected.remove(part.target.pos)) throw incomplete();
                    newRoots.put(part.target, root.target.pos);
                }
            }
            covered += 1 + subjects.size();
        }
        // Also rejects selections containing subjects but no main block.
        if (covered != parts.size()) throw incomplete();
        if (!wireless.validate()) throw new Refusal("teleport.reason.wireless_conflict");
    }

    public static Refusal incomplete() {
        return new Refusal("teleport.reason.incomplete_device");
    }

    public void restore(ServerLevel level, BlockEntity entity) {
        if (entity instanceof MultiBlockEntity part && !part.isMain()) {
            var main = newRoots.get(new Address(level, part.getBlockPos()));
            if (main == null) throw incomplete();
            part.setMainPos(main);
        }
    }

    public void commit() {
        wireless.commit();
    }

    public void rollback() {
        wireless.rollback();
    }
}
