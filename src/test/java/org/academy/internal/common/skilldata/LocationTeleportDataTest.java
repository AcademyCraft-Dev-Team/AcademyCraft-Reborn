package org.academy.internal.common.skilldata;

import com.google.gson.Gson;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LocationTeleportDataTest {
    @Test
    void migratesLegacySharedSelectionToBothTeleportUses() {
        var data = new Gson().fromJson("""
                {
                  "marks": [
                    {"name":"A","dimension":"minecraft:overworld","x":1,"y":2,"z":3},
                    {"name":"B","dimension":"minecraft:overworld","x":4,"y":5,"z":6}
                  ],
                  "selectedMarkIndex": 1
                }
                """, LocationTeleportData.class);

        assertEquals(1, data.getQuickMarkIndex());
        assertEquals(1, data.getDefensiveMarkIndex());
    }

    @Test
    void adjustsQuickAndDefensiveSelectionsIndependentlyAfterRemoval() {
        var data = new LocationTeleportData();
        data.getMarks().add(new LocationTeleportData.Mark("A", "minecraft:overworld", 1, 2, 3));
        data.getMarks().add(new LocationTeleportData.Mark("B", "minecraft:overworld", 4, 5, 6));
        data.getMarks().add(new LocationTeleportData.Mark("C", "minecraft:overworld", 7, 8, 9));
        data.setQuickMarkIndex(1);
        data.setDefensiveMarkIndex(2);

        data.getMarks().remove(1);
        data.adjustSelectionsAfterRemoval(1);

        assertEquals(-1, data.getQuickMarkIndex());
        assertEquals(1, data.getDefensiveMarkIndex());
    }

    @Test
    void removesDuplicateDeathMarksTogetherWithoutShiftingUnrelatedFlags() {
        var data = new LocationTeleportData();
        var death = new LocationTeleportData.Mark("death", "minecraft:the_end", 3, 5, 7);
        var home = new LocationTeleportData.Mark("home", "minecraft:overworld", 1, 2, 3);
        data.addMark(death);
        data.addMark(death);
        data.addMark(death);
        data.addMark(home);
        data.setQuickMarkIndex(2);
        data.setDefensiveMarkIndex(3);
        var revision = data.getMarksRevision();

        assertTrue(data.removeMarks(1, 2, revision));
        assertEquals(List.of(death, home), data.getMarks());
        assertEquals(-1, data.getQuickMarkIndex());
        assertEquals(1, data.getDefensiveMarkIndex());
        assertFalse(data.removeMarks(0, 1, revision));
        assertFalse(data.removeMarks(-1, 0, data.getMarksRevision()));
        assertFalse(data.removeMarks(1, 0, data.getMarksRevision()));
        assertFalse(data.removeMarks(0, 2, data.getMarksRevision()));
        assertEquals(List.of(death, home), data.getMarks());
    }
}
