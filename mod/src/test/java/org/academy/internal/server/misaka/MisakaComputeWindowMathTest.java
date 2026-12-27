package org.academy.internal.server.misaka;

import net.minecraft.resources.ResourceLocation;
import org.academy.api.common.misaka.MisakaComputeAccess;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MisakaComputeWindowMathTest {
    private static final ResourceLocation A = ResourceLocation.parse("academy:a");
    private static final ResourceLocation B = ResourceLocation.parse("academy:b");

    @Test
    void finalReceiptsHaveTheWindowThatWasJustBilled() {
        var network = UUID.randomUUID();
        assertEquals(0, new MisakaComputeAccess.FinalGrant(network, 7, 1, 2f).window());
        assertEquals(0, new MisakaComputeAccess.FinalGrant(network, 7, 20, 2f).window());
        assertEquals(1, new MisakaComputeAccess.FinalGrant(network, 8, 21, 2f).window());
    }

    @Test
    void singleCallerMayFillEntirePool() {
        var grants = MisakaComputeWindowMath.flushActualCalls(
                10f,
                List.of(new MisakaComputeWindowMath.Call(A, 10f, 40))
        );
        assertEquals(1, grants.size());
        assertEquals(10f, grants.getFirst().amount(), 0.001f);
    }

    @Test
    void multiCallerSplitsByWeightThenFillsRemainder() {

        var grants = MisakaComputeWindowMath.flushActualCalls(
                10f,
                List.of(
                        new MisakaComputeWindowMath.Call(A, 10f, 40),
                        new MisakaComputeWindowMath.Call(B, 10f, 60)
                )
        );
        assertEquals(2, grants.size());
        float a = grants.stream().filter(g -> g.id().equals(A)).findFirst().orElseThrow().amount();
        float b = grants.stream().filter(g -> g.id().equals(B)).findFirst().orElseThrow().amount();
        assertEquals(4f, a, 0.001f);
        assertEquals(6f, b, 0.001f);
        assertEquals(10f, a + b, 0.001f);
    }

    @Test
    void multiCallerPass2FillsWhenSoftCapsUndershoot() {

        var grants = MisakaComputeWindowMath.flushActualCalls(
                10f,
                List.of(
                        new MisakaComputeWindowMath.Call(A, 2f, 50),
                        new MisakaComputeWindowMath.Call(B, 10f, 50)
                )
        );
        float a = grants.stream().filter(g -> g.id().equals(A)).findFirst().orElseThrow().amount();
        float b = grants.stream().filter(g -> g.id().equals(B)).findFirst().orElseThrow().amount();
        assertEquals(2f, a, 0.001f);
        assertEquals(8f, b, 0.001f);
    }

    @Test
    void forceReceivesReservedPlusActualLeftover() {

        float total = MisakaComputeWindowMath.forceDelivery(60f, 30f, 60, 60);
        assertEquals(90f, total, 0.001f);
    }

    @Test
    void forceExtraSplitsByWeight() {
        float a = MisakaComputeWindowMath.forceDelivery(20f, 10f, 40, 100);
        float b = MisakaComputeWindowMath.forceDelivery(30f, 10f, 60, 100);
        assertEquals(24f, a, 0.001f);
        assertEquals(36f, b, 0.001f);
        assertTrue(a + b > 50f);
    }
}
