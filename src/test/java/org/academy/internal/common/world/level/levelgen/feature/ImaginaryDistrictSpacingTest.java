package org.academy.internal.common.world.level.levelgen.feature;

import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ImaginaryDistrictSpacingTest {
    @Test
    void oneCandidatePerRegionAcrossTheOriginAndStableSeeds() {
        for (int regionX : new int[]{-2, -1, 0, 1}) {
            for (int regionZ : new int[]{-2, -1, 0, 1}) {
                int candidates = 0;
                for (int x = 0; x < 160; x++) {
                    for (int z = 0; z < 160; z++) {
                        var chunk = new ChunkPos(regionX * 160 + x, regionZ * 160 + z);
                        var candidate = ImaginaryDistrictSpacing.candidate(17, chunk, 160, 1);
                        if (candidate == null) continue;
                        assertEquals(chunk, ImaginaryDistrictSpacing.candidateChunk(17, regionX, regionZ, 160, 1));
                        assertNull(ImaginaryDistrictSpacing.candidate(17, chunk, 160, 0));
                        var repeat = ImaginaryDistrictSpacing.candidate(17, chunk, 160, 1);
                        assertNotNull(repeat);
                        assertEquals(candidate.nextLong(), repeat.nextLong());
                        candidates++;
                    }
                }
                assertEquals(1, candidates);
            }
        }
    }

    @Test
    void halfChanceIsAppliedAfterChoosingTheChunk() {
        int admitted = 0;
        for (int seed = 0; seed < 256; seed++) {
            var located = ImaginaryDistrictSpacing.candidateChunk(seed, 0, 0, 16, 0.5);
            int matches = 0;
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    var chunk = new ChunkPos(x, z);
                    if (ImaginaryDistrictSpacing.candidate(seed, chunk, 16, 0.5) == null) continue;
                    assertEquals(located, chunk);
                    assertNotNull(ImaginaryDistrictSpacing.candidate(seed, chunk, 16, 1));
                    matches++;
                    admitted++;
                }
            }
            assertEquals(located == null ? 0 : 1, matches);
        }
        assertTrue(admitted >= 104 && admitted <= 152, "admitted regions: " + admitted);
    }
}
