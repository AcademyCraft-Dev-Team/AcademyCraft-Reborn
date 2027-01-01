package org.academy.addon;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.lifecycle.ClientStartedEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.academy.addon.client.gui.screen.AddonScreenSmoke;

@EventBusSubscriber(Dist.CLIENT)
public final class AddonSmokeLauncher {
    private AddonSmokeLauncher() {
    }

    @SubscribeEvent
    public static void start(ClientStartedEvent ignored) {
        if (Boolean.getBoolean("academy.addon.screenSmoke")) NeoForge.EVENT_BUS.register(new AddonScreenSmoke());
    }
}
