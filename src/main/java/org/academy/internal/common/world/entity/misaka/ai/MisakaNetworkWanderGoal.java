package org.academy.internal.common.world.entity.misaka.ai;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.common.world.entity.misaka.WanderStyle;
import org.academy.internal.server.world.level.storage.MisakaSisterRoster;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

public final class MisakaNetworkWanderGoal extends Goal {
    private static final int INNER_RADIUS_CHUNKS = 1;
    private final MisakaSisterEntity sister;
    private boolean enabled = true;
    private int repathCooldown;

    public MisakaNetworkWanderGoal(MisakaSisterEntity sister) {
        this.sister = sister;
        setFlags(EnumSet.of(Flag.MOVE));
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    @Override
    public boolean canUse() {
        if (!enabled || !sister.isAwakened() || sister.isIncapacitated() || sister.isSleeping()
                || sister.getWanderStyle() != WanderStyle.FREE_MOVE) {
            return false;
        }
        if (repathCooldown > 0) {
            repathCooldown--;
            return false;
        }
        repathCooldown = 40;
        return pickWanderTarget();
    }

    @Override
    public boolean canContinueToUse() {
        var path = sister.getNavigation().getPath();
        return enabled && sister.isAwakened() && !sister.isSleeping() && sister.getWanderStyle() == WanderStyle.FREE_MOVE
                && path != null && !path.isDone() && sister.level() instanceof ServerLevel level
                && level.isPositionEntityTicking(path.getNextNodePos()) && level.isPositionEntityTicking(path.getTarget())
                && !sister.getNavigation().isDone();
    }

    @Override
    public void stop() {
        sister.getNavigation().stop();
        repathCooldown = 40;
    }

    private boolean pickWanderTarget() {
        var record = sister.rosterRecord().orElse(null);
        if (record == null || !(sister.level() instanceof ServerLevel level)) {
            return false;
        }

        int chunkX;
        int chunkZ;
        // Unbound is treated as "too far from core": stay near wanderAnchorChunk.
        boolean farFromCore = record.networkNodePos == null
                || chebyshevDistance(sister.chunkPosition(), ChunkPos.containing(record.networkNodePos))
                > INNER_RADIUS_CHUNKS;
        if (farFromCore) {
            var fallback = record.networkNodePos != null
                    ? ChunkPos.containing(record.networkNodePos)
                    : sister.chunkPosition();
            if (record.wanderAnchorChunk == null) {
                record.wanderAnchorChunk = fallback;
                MisakaSisterRoster.get(level.getServer()).setDirty();
            }
            chunkX = record.wanderAnchorChunk.x();
            chunkZ = record.wanderAnchorChunk.z();
        } else {
            var core = ChunkPos.containing(record.networkNodePos);
            List<ChunkPos> bedChunks = findBedChunks(level, core);
            if (!bedChunks.isEmpty()) {
                ChunkPos bedChunk = bedChunks.get(sister.getRandom().nextInt(bedChunks.size()));
                chunkX = bedChunk.x();
                chunkZ = bedChunk.z();
            } else {
                chunkX = core.x() + sister.getRandom().nextInt(INNER_RADIUS_CHUNKS * 2 + 1) - INNER_RADIUS_CHUNKS;
                chunkZ = core.z() + sister.getRandom().nextInt(INNER_RADIUS_CHUNKS * 2 + 1) - INNER_RADIUS_CHUNKS;
            }
        }

        for (int attempt = 0; attempt < 8; attempt++) {
            int x = chunkX * 16 + sister.getRandom().nextInt(16);
            int z = chunkZ * 16 + sister.getRandom().nextInt(16);
            if (!level.isPositionEntityTicking(new BlockPos(x, sister.getBlockY(), z))) continue;
            int y = level.getHeight(
                    Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            var feet = new BlockPos(x, y, z);
            // Heightmap can land on powder snow; walking there sinks and freezes.
            if (sister.level().getBlockState(feet).is(Blocks.POWDER_SNOW)
                    || sister.level().getBlockState(feet.below()).is(Blocks.POWDER_SNOW)) {
                continue;
            }
            return sister.getNavigation().moveTo(x + 0.5, y, z + 0.5, 0.6);
        }
        return false;
    }

    private static List<ChunkPos> findBedChunks(ServerLevel level, ChunkPos core) {
        var beds = new ArrayList<ChunkPos>();
        for (int dx = -INNER_RADIUS_CHUNKS; dx <= INNER_RADIUS_CHUNKS; dx++) {
            for (int dz = -INNER_RADIUS_CHUNKS; dz <= INNER_RADIUS_CHUNKS; dz++) {
                var chunk = level.getChunkSource().getChunkNow(core.x() + dx, core.z() + dz);
                if (chunk == null) continue;
                for (var entity : chunk.getBlockEntities().values()) {
                    if (entity.getBlockState().is(BlockTags.BEDS) && level.isPositionEntityTicking(entity.getBlockPos())) {
                        beds.add(chunk.getPos());
                        break;
                    }
                }
            }
        }
        return beds;
    }

    private static int chebyshevDistance(ChunkPos a, ChunkPos b) {
        return Math.max(Math.abs(a.x() - b.x()), Math.abs(a.z() - b.z()));
    }
}
