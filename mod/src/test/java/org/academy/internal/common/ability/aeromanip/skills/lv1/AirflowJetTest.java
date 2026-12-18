package org.academy.internal.common.ability.aeromanip.skills.lv1;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AirflowJetTest {
    @Test
    void vectorTravelAccumulatesAsMaceFallMomentum() {
        assertEquals(7.0, AirflowJet.Server.accumulateMaceMomentum(
                2.0,
                5.0,
                new Vec3(0.0, 0.0, 2.0)
        ));
        assertEquals(4.0, AirflowJet.Server.accumulateMaceMomentum(
                4.0,
                1.0,
                new Vec3(Double.NaN, 0.0, 0.0)
        ));
    }

    @Test
    void chargeMilestonesImproveTheMatchingReleaseTier() {
        assertEquals(4.0f, AirflowJet.INSTANT_AIR_COST);
        assertEquals(8.0f, AirflowJet.HALF_AIR_COST);
        assertEquals(16.0f, AirflowJet.FULL_AIR_COST);
        assertEquals(1.5, AirflowJet.instantDamage(false), 1.0E-9);
        assertEquals(2.0, AirflowJet.instantDamage(true), 1.0E-9);
        assertEquals(1.35, AirflowJet.halfLaunchSpeed(false), 1.0E-9);
        assertEquals(1.62, AirflowJet.halfLaunchSpeed(true), 1.0E-9);
        assertEquals(30, AirflowJet.fullPropulsionPaymentInterval(false));
        assertEquals(40, AirflowJet.fullPropulsionPaymentInterval(true));
    }

    @Test
    void fullPropulsionRetainsTheSubmersionAndProficiencyMultipliersAtNinetyPercentSpeed() {
        assertEquals(2.115, AirflowJet.fullPropulsionSpeed(false, false), 1.0E-9);
        assertEquals(2.538, AirflowJet.fullPropulsionSpeed(true, false), 1.0E-9);
        assertEquals(0.846, AirflowJet.fullPropulsionSpeed(false, true), 1.0E-9);
        assertEquals(1.0152, AirflowJet.fullPropulsionSpeed(true, true), 1.0E-9);
    }
}
