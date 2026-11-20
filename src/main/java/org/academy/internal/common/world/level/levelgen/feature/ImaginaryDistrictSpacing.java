package org.academy.internal.common.world.level.levelgen.feature;

import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import org.jspecify.annotations.Nullable;

public final class ImaginaryDistrictSpacing {
    private static final long SALT = 0xBCB729D944784E03L;

    private ImaginaryDistrictSpacing() {
    }

    static @Nullable RandomSource candidate(long seed, ChunkPos chunk, int regionChunks, double chance) {
        int size = regionSize(regionChunks);
        int regionX = Math.floorDiv(chunk.x(), size);
        int regionZ = Math.floorDiv(chunk.z(), size);
        var random = regionRandom(seed, regionX, regionZ);
        int x = random.nextInt(size);
        int z = random.nextInt(size);
        return Math.floorMod(chunk.x(), size) == x && Math.floorMod(chunk.z(), size) == z
                && passesChance(random, chance) ? random : null;
    }

    public static int regionSize(int configuredSize) {
        return Math.clamp(configuredSize, 16, 4096);
    }

    public static @Nullable ChunkPos candidateChunk(long seed, int regionX, int regionZ, int regionChunks, double chance) {
        int size = regionSize(regionChunks);
        var random = regionRandom(seed, regionX, regionZ);
        int x = regionX * size + random.nextInt(size);
        int z = regionZ * size + random.nextInt(size);
        return passesChance(random, chance) ? new ChunkPos(x, z) : null;
    }

    private static RandomSource regionRandom(long seed, int regionX, int regionZ) {
        return RandomSource.create(seed ^ SALT ^ (regionX * 341873128712L) ^ (regionZ * 132897987541L));
    }

    private static boolean passesChance(RandomSource random, double chance) {
        return random.nextDouble() < Math.clamp(chance, 0.0, 1.0);
    }
}
