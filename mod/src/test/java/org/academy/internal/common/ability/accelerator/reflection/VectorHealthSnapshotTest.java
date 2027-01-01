package org.academy.internal.common.ability.accelerator.reflection;

import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VectorHealthSnapshotTest {
    private static final UUID OWNER = UUID.randomUUID();
    private static final Identifier LEVEL = Identifier.withDefaultNamespace("overworld");

    private static VectorHealthSnapshot value(long generation, long revision, boolean active, float hp) {
        return new VectorHealthSnapshot(OWNER, 15, LEVEL, generation, revision, active, hp, 20, 50);
    }

    @Test
    void acceptsAuthorizedReductionsAndRejectsStaleOrForeignStates() {
        var full = value(1, 2, true, 20);
        var hurt = value(1, 3, true, 16);
        assertTrue(full.newerThan(VectorHealthSnapshot.EMPTY, false));
        assertTrue(hurt.newerThan(full, true));
        assertFalse(full.newerThan(hurt, true));
        assertFalse(hurt.newerThan(hurt, true));
        assertFalse(hurt.newerThan(full, false));
        assertFalse(new VectorHealthSnapshot(UUID.randomUUID(), 15, LEVEL, 1, 4, true, 20, 20, 51)
                .newerThan(full, true));
        assertFalse(new VectorHealthSnapshot(OWNER, 15, Identifier.withDefaultNamespace("the_end"), 1, 4, true, 20, 20, 51)
                .newerThan(full, true));
    }

    @Test
    void deactivationAndDeathEndTheGeneration() {
        var before = value(3, 1, true, 4);
        var death = value(3, 2, false, 0);
        assertTrue(death.newerThan(before, true));
        assertTrue(value(3, 2, false, 4).newerThan(before, true));
        assertFalse(value(3, 3, true, 4).newerThan(death, true));
        var respawn = value(4, 1, true, 20);
        assertTrue(respawn.newerThan(death, false));
        assertFalse(death.newerThan(respawn, false));
        assertTrue(respawn.fresh(70));
        assertFalse(respawn.fresh(111));
        assertFalse(respawn.fresh(49));
    }

    @Test
    void invalidSnapshotsCannotReplaceTheLastGoodState() {
        var previous = value(3, 3, true, 8);
        for (float hp : new float[]{Float.NaN, Float.POSITIVE_INFINITY, -1, 21, 0}) {
            assertFalse(value(3, 4, true, hp).newerThan(previous, true));
        }
    }
}
