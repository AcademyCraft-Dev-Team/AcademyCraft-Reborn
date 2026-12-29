package org.academy.internal.common.ability.program;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.visitors.CollectFields;
import net.minecraft.nbt.visitors.FieldSelector;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Util;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.status.ChunkPyramid;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.storage.ChunkScanAccess;
import net.minecraft.world.level.chunk.storage.SerializableChunkData;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;
import org.academy.AcademyCraft;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.concurrent.CompletableFuture;

/** Check the same persisted dependencies as ChunkGenerationTask.canLoadWithoutGeneration, before ticketing. */
final class ProgramChunkPreflight {
    private ProgramChunkPreflight() {}

    static CompletableFuture<Boolean> generated(ServerLevel level, ChunkPos center) {
        int radius = ProgramChunkLeases.RADIUS;
        var source = level.getChunkSource();
        var dependencies = ChunkPyramid.LOADING_PYRAMID.getStepTo(ChunkStatus.FULL).accumulatedDependencies();
        int extent = radius + dependencies.getRadius();
        var probes = new ArrayList<Probe>();
        var regions = new HashSet<String>();
        for (int x = -extent; x <= extent; x++) {
            for (int z = -extent; z <= extent; z++) {
                var pos = new ChunkPos(center.x() + x, center.z() + z);
                int distance = Math.max(Math.abs(x), Math.abs(z)) - radius;
                var needed = distance <= 0 ? ChunkStatus.FULL : dependencies.get(distance);
                var resident = source.chunkMap.getLatestStatus(pos.pack());
                if (resident != null && resident.isOrAfter(needed)) continue;
                probes.add(new Probe(pos, needed));
                regions.add("r." + pos.getRegionX() + "." + pos.getRegionZ() + ".mca");
            }
        }
        if (probes.isEmpty()) return CompletableFuture.completedFuture(true);

        // RegionFileStorage opens missing files with CREATE even for scans. Never probe an absent region.
        var folder = DimensionType.getStorageFolder(level.dimension(),
                level.getServer().getWorldPath(LevelResource.ROOT)).resolve("region");
        var scanner = source.chunkScanner();
        var completion = new CompletableFuture<Boolean>();
        var result = CompletableFuture.supplyAsync(() -> {
            for (var file : regions) {
                if (!Files.isRegularFile(folder.resolve(file))) {
                    AcademyCraft.LOGGER.debug("Phase preflight: no region {}", folder.resolve(file));
                    return false;
                }
            }
            return true;
        }, Util.ioPool());
        // Serial reads short-circuit on the first missing chunk, with at most one I/O in flight per lease.
        for (var probe : probes) {
            result = result.thenCompose(ok -> ok && !completion.isCancelled()
                    ? probe.scan(scanner) : CompletableFuture.completedFuture(false));
        }
        result.whenComplete((ok, failure) -> {
            if (failure == null) completion.complete(ok);
            else {
                AcademyCraft.LOGGER.debug("Phase preflight failed at " + center, failure);
                completion.completeExceptionally(failure);
            }
        });
        return completion;
    }

    private record Probe(ChunkPos pos, ChunkStatus needed) {
        CompletableFuture<Boolean> scan(ChunkScanAccess scanner) {
            var fields = new CollectFields(new FieldSelector(StringTag.TYPE, "Status"),
                    new FieldSelector(IntTag.TYPE, "xPos"), new FieldSelector(IntTag.TYPE, "zPos"));
            return scanner.scanChunk(pos, fields).thenApply(ignored -> {
                boolean ready = fields.getResult() instanceof CompoundTag tag
                        && tag.getIntOr("xPos", Integer.MIN_VALUE) == pos.x()
                        && tag.getIntOr("zPos", Integer.MIN_VALUE) == pos.z()
                        && SerializableChunkData.getChunkStatusFromTag(tag).isOrAfter(needed);
                if (!ready) AcademyCraft.LOGGER.debug("Phase preflight: {} requires {}, got {}", pos, needed, fields.getResult());
                return ready;
            });
        }
    }
}
