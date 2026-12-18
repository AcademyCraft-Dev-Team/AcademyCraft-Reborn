package org.academy.internal.common.world.entity.misaka.protection;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MisakaVitalSnapshotTest {
    @Test
    void lethalAcceptedDamageStopsAtOneAndOnlyOneIsDowned() {
        var initial = MisakaVitalSnapshot.initial();
        var wounded = initial.withHealth(1.01f);
        assertFalse(wounded.incapacitated());
        var downed = wounded.withHealth(-100.0f);
        assertEquals(1.0f, downed.health());
        assertTrue(downed.incapacitated());
        assertEquals(20.0f, initial.health(), "Previous accepted state remains available for rollback");
        assertEquals(wounded.revision() + 1, downed.revision());
    }

    @Test
    void malformedSubmissionsCannotReplaceTheLastAcceptedSnapshot() {
        var wounded = MisakaVitalSnapshot.initial().withHealth(7.0f);
        for (float invalid : new float[]{Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}) {
            assertSame(wounded, wounded.withHealth(invalid));
            assertSame(wounded, wounded.withMaximum(invalid));
        }
    }

    @Test
    void maximumReductionKeepsTwentyFloorAndClampsCurrentHealthTogether() {
        var boosted = MisakaVitalSnapshot.initial().withMaximum(40.0f).withHealth(35.0f);
        var reduced = boosted.withMaximum(0.0f);
        assertEquals(20.0f, reduced.maximum());
        assertEquals(20.0f, reduced.health());
        assertFalse(reduced.incapacitated());
        assertEquals(40.0f, boosted.maximum());
        assertEquals(35.0f, boosted.health());
    }

    @Test
    void acceptedHealingLeavesDownedStateAndCannotExceedMaximum() {
        var downed = MisakaVitalSnapshot.initial().withHealth(1.0f);
        var recovered = downed.withHealth(10.0f);
        assertFalse(recovered.incapacitated());
        assertEquals(10.0f, recovered.health());
        assertEquals(20.0f, recovered.withHealth(Float.MAX_VALUE).health());
    }
}
