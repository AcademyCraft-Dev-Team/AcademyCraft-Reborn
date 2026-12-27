package org.academy.internal.common.structure.upgrade.lifecycle;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.LinkedHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SkillStructureRestorationTest {
    @Test
    void recoverySkipsUnloadedDimensionsAndPicksUpNewDimensionsOnTheNextRound() {
        var overworld = dimension("overworld");
        var removed = dimension("removed");
        var existing = dimension("existing");
        var added = dimension("added");
        var levels = new LinkedHashMap<ResourceKey<Level>, String>();
        levels.put(overworld, "overworld");
        levels.put(removed, "old instance");
        levels.put(existing, "existing");
        var pending = new ArrayDeque<ResourceKey<Level>>();
        var loaded = levels.keySet();

        assertEquals(overworld, SkillStructureRestoration.nextRecoveryLevel(pending, loaded));
        levels.remove(removed);
        levels.put(added, "new instance");

        assertEquals(existing, SkillStructureRestoration.nextRecoveryLevel(pending, loaded));
        assertEquals(overworld, SkillStructureRestoration.nextRecoveryLevel(pending, loaded));
        assertEquals(existing, SkillStructureRestoration.nextRecoveryLevel(pending, loaded));
        assertEquals(added, SkillStructureRestoration.nextRecoveryLevel(pending, loaded));
    }

    @Test
    void recoveryRefreshesWhenAllPendingDimensionsUnload() {
        var first = dimension("first");
        var removed = dimension("removed");
        var replacement = dimension("replacement");
        var levels = new LinkedHashMap<ResourceKey<Level>, String>();
        levels.put(first, "first");
        levels.put(removed, "removed");
        var pending = new ArrayDeque<ResourceKey<Level>>();
        var loaded = levels.keySet();

        assertEquals(first, SkillStructureRestoration.nextRecoveryLevel(pending, loaded));
        levels.clear();
        levels.put(replacement, "replacement");
        assertEquals(replacement, SkillStructureRestoration.nextRecoveryLevel(pending, loaded));
        levels.clear();
        assertNull(SkillStructureRestoration.nextRecoveryLevel(pending, loaded));
    }

    private static ResourceKey<Level> dimension(String path) {
        return ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath("academy", path));
    }
}
