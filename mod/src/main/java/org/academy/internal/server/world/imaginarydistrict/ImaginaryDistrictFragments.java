package org.academy.internal.server.world.imaginarydistrict;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.world.level.levelgen.structure.ImaginaryDistrictFragmentChunk;
import org.jspecify.annotations.Nullable;

final class ImaginaryDistrictFragments {
    private ImaginaryDistrictFragments() {
    }

    static @Nullable ImaginaryDistrictFragmentChunk at(ServerLevel level, BlockPos pos) {
        if (!level.dimension().equals(Level.OVERWORLD)) return null;
        var chunk = level.getChunkSource().getChunkNow(
                SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()));
        if (chunk == null) return null;
        var fragment = chunk.getExistingDataOrNull(AttachmentTypes.IMAGINARY_DISTRICT_FRAGMENT.get());
        return fragment == null ? null : fragment.orElse(null);
    }

    static @Nullable BlockPos findLoaded(ServerPlayer player, double radius) {
        if (!player.serverLevel().dimension().equals(Level.OVERWORLD)) return null;
        var center = player.chunkPosition();
        int chunkRadius = (int) Math.ceil(radius / 16);
        double nearestDistance = radius * radius;
        BlockPos nearest = null;
        for (int z = center.z - chunkRadius; z <= center.z + chunkRadius; z++) {
            for (int x = center.x - chunkRadius; x <= center.x + chunkRadius; x++) {
                var fragment = at(player.serverLevel(), new BlockPos(SectionPos.sectionToBlockCoord(x), 0,
                        SectionPos.sectionToBlockCoord(z)));
                if (fragment == null || fragment.poolCells().isEmpty()) continue;
                for (var candidate : fragment.poolCells()) {
                    if (fragment.poolCells().contains(candidate.above())) continue;
                    double distance = player.distanceToSqr(Vec3.atCenterOf(candidate));
                    if (distance < nearestDistance) {
                        nearestDistance = distance;
                        nearest = candidate;
                    }
                }
            }
        }
        return nearest;
    }
}
