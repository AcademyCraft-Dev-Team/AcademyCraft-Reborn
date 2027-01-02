package org.academy.api.common.geometry;

import com.mojang.serialization.JsonOps;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MaterialHeatTest {
    @Test
    void separatedBoresCoolIndependentlyAndSurviveTrackingAndSeparation() {
        var first = new Vec3(.15, .5, 0);
        var second = new Vec3(.85, .5, 0);
        var grid = MaterialGrid.FULL.melt(first, first.add(0, 0, 1), .1, MaterialGrid.UNIT, MaterialGrid.FULL, 30);
        grid = grid.melt(second, second.add(0, 0, 1), .1, MaterialGrid.UNIT, MaterialGrid.FULL, 2500);
        var saved = MaterialGrid.CODEC.encodeStart(JsonOps.INSTANCE, grid).getOrThrow();
        var restored = MaterialGrid.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        assertEquals(0, restored.heat().at(first, 2502));
        assertEquals(1, restored.heat().at(second, 2600));
        float ember = restored.heat().at(second, 3750);
        assertTrue(ember > 0 && ember < 1);
        assertTrue(restored.heat().at(second, 2601) < 1);
        assertTrue(restored.heat().at(second, 4899) > 0);
        assertEquals(0, restored.heat().at(second, 4900));
        var relit = restored.melt(first, first.add(0, 0, 1), .1, MaterialGrid.UNIT, MaterialGrid.FULL, 4900);
        assertTrue(relit.sameOccupancy(restored));
        assertEquals(1, relit.heat().at(first, 4900));
        assertEquals(0, relit.heat().at(second, 4900));
        var piece = MaterialGrid.box(0, 0, 0, 7, 16, 16).withHeat(relit.heat());
        assertEquals(relit.heat().at(first, 6100), piece.heat().at(first, 6100));
        assertSame(relit, relit.melt(first, first.add(0, 0, 1), .1, MaterialGrid.UNIT, MaterialGrid.FULL, 4900));
        assertEquals(4901, relit.melt(first, first.add(0, 0, 1), .1, MaterialGrid.UNIT, MaterialGrid.FULL, 4901).heat().lastTick());
    }

    @Test
    void manyIndependentContactsKeepBoundedSerializableHistory() {
        var heat = MaterialHeat.COLD;
        for (int i = 0; i < 120; i++) {
            int x = i % 16, y = i / 16;
            heat = heat.touch(MaterialGrid.box(x, y, 1, x + 1, y + 1, 2), i * 16L);
        }
        var grid = MaterialGrid.FULL.withHeat(heat);
        var encoded = MaterialGrid.CODEC.encodeStart(JsonOps.INSTANCE, grid).getOrThrow();
        assertEquals(119 * 16, MaterialGrid.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow().heat().lastTick());
        assertTrue(heat.patches().size() <= 32);
    }
}
