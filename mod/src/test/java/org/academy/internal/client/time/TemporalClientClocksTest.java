package org.academy.internal.client.time;

import net.minecraft.client.DeltaTracker;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class TemporalClientClocksTest {
    @Test
    void elapsedTimeScalesWithoutChangingSimulationKeyframePhase() {
        var simulation = new DeltaTracker() {
            @Override
            public float getGameTimeDeltaTicks() {
                return 0.25F;
            }

            @Override
            public float getGameTimeDeltaPartialTick(boolean ignoreFrozenGame) {
                return ignoreFrozenGame ? 0.625F : 1.0F;
            }

            @Override
            public float getRealtimeDeltaTicks() {
                return 0.5F;
            }
        };
        for (double rate : new double[] { 0.0D, 0.25D, 2.0D }) {
            var render = new TemporalClientClocks.FrameClock(simulation, rate, false);
            assertEquals((float) (0.25D * rate), render.getGameTimeDeltaTicks());
            assertEquals(0.625F, render.getGameTimeDeltaPartialTick(true));
            assertEquals(1.0F, render.getGameTimeDeltaPartialTick(false));
            assertEquals(0.5F, render.getRealtimeDeltaTicks());
            assertSame(simulation, TemporalClientClocks.simulationTracker(render));
        }
        assertEquals(0.0F, new TemporalClientClocks.FrameClock(simulation, 2.0D, true).getGameTimeDeltaTicks());
    }
}
