package org.academy.addon.client.gui.screen;

import org.academy.addon.client.darkmatter.DarkmatterClientState;
import org.academy.addon.common.darkmatter.network.SyncDarkmatterStatePacket;
import org.junit.jupiter.api.Test;
import org.misaka.api.common.network.NetworkManager;
import org.misaka.api.common.network.packet.Clientbound;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DarkmatterShapingScreenTest {
    @Test
    void shapingReceivesLevelChangesThroughTheClientNetworkAndClearsOnDisconnect() {
        var network = new NetworkManager<>(Clientbound.class, Object.class);
        network.register(DarkmatterClientState.class);
        try {
            for (int level = 1; level <= 5; level++) {
                network.dispatchPacket(new SyncDarkmatterStatePacket(
                        level, level * 50, level * 20, false, 10, 3, 2), new Object());
                assertEquals(level, DarkmatterClientState.level());
                assertEquals(level * 50, DarkmatterClientState.totalPoints());
                assertEquals(level * 20, DarkmatterClientState.alphaPoints());
            }
            DarkmatterClientState.clearLocal();
            assertEquals(0, DarkmatterClientState.level());
            assertEquals(0, DarkmatterClientState.totalPoints());
            assertEquals(0.0f, DarkmatterClientState.naturalMatter());
        } finally {
            network.unregister(DarkmatterClientState.class);
            DarkmatterClientState.clearLocal();
        }
    }

    @Test
    void modifierTooltipWidthStaysInsideSmallScreens() {
        assertEquals(180, DarkmatterShapingScreen.modifierTooltipTextWidth(640));
        assertEquals(96, DarkmatterShapingScreen.modifierTooltipTextWidth(120));
        assertEquals(1, DarkmatterShapingScreen.modifierTooltipTextWidth(20));
    }
}
