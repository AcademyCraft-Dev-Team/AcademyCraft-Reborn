package org.academy.internal.common.ability.aeromanip.movement;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HighSpeedJetThrustTest {
    @Test
    void simultaneousJetsAddAccelerationAndSpeedAllowance() {
        var thrust = new HighSpeedJetThrust.Thrust();
        var east = new Vec3(1, 0, 0);
        thrust.add(east, 0.12);
        assertEquals(6.0, thrust.speedLimit());
        thrust.add(east, 0.15);
        assertEquals(0.27, thrust.delta.x, 1e-9);
        assertEquals(12.0, thrust.speedLimit());
    }

    @Test
    void oppositeJetsCancelWithoutDiscardingPerpendicularThrust() {
        var thrust = new HighSpeedJetThrust.Thrust();
        thrust.add(new Vec3(0, 0, 1), 0.12);
        thrust.add(new Vec3(1, 0, 0), 0.15);
        thrust.add(new Vec3(0, 0, -1), 0.12);
        assertEquals(new Vec3(0.15, 0, 0), thrust.delta);
    }
}
