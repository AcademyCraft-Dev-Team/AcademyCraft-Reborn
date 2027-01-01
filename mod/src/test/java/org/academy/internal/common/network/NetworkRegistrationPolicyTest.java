package org.academy.internal.common.network;

import org.junit.jupiter.api.Test;
import org.misaka.api.common.network.NetworkManager;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Serverbound;

import static org.junit.jupiter.api.Assertions.assertEquals;

class NetworkRegistrationPolicyTest {
    @Test
    void staticRegistrationIsIdempotentAcrossServerRestarts() {
        var manager = new NetworkManager<>(Serverbound.class, Object.class);
        TestListener.handled = 0;

        manager.register(TestListener.class);
        manager.register(TestListener.class);
        manager.dispatchPacket(new TestPacket(), new Object());

        assertEquals(1, TestListener.handled);
    }

    public static final class TestListener {
        private static int handled;

        @SubscribePacket
        public static void handle(TestPacket ignored) {
            handled++;
        }
    }

    public static final class TestPacket implements Serverbound {
    }
}
