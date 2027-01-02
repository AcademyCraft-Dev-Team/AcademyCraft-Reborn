package org.academy.internal.common.structure.sable.validation;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;

@EventBusSubscriber
public final class SableSmokeSetup {
    private SableSmokeSetup() {}

    @SubscribeEvent
    public static void setup(ServerAboutToStartEvent event) {
        if (Boolean.getBoolean("academy.sable.retention")) {
            if (Boolean.getBoolean("academy.sable.smoke")) throw new IllegalStateException("Conflicting Sable probes");
            SableStructureRetentionSmoke.initialize();
        } else if (Boolean.getBoolean("academy.sable.smoke")) {
            SableStructureSmoke.initialize();
        }
    }
}
