package org.academy.internal.common.world.damagesource;

import net.neoforged.bus.api.BusBuilder;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import org.academy.api.server.entity.SimulatedLivingDeathEvent;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrueDamageCompatibilityTest {
    @Test
    void simulatedDeathCannotBeCancelledOrHiddenFromOrdinaryDeathListeners() {
        var bus = BusBuilder.builder().build();
        var received = new ArrayList<String>();
        bus.addListener(EventPriority.HIGHEST, false, LivingDeathEvent.class, event -> {
            received.add("first");
            event.setCanceled(true);
        });
        bus.addListener(EventPriority.NORMAL, false, LivingDeathEvent.class,
                event -> received.add("ordinary"));
        bus.addListener(EventPriority.LOWEST, false, SimulatedLivingDeathEvent.class,
                event -> received.add("simulated"));

        var simulated = bus.post(new SimulatedLivingDeathEvent(null, null));
        assertFalse(simulated.isCanceled());
        assertEquals(List.of("first", "ordinary", "simulated"), received);

        received.clear();
        var ordinary = bus.post(new LivingDeathEvent(null, null));
        assertTrue(ordinary.isCanceled());
        assertEquals(List.of("first"), received);
    }
}
