package org.academy.api.common.structure.upgrade;

import static org.academy.AcademyCraft.STRUCTURES;

public final class StructureDamages {
    private StructureDamages() {
    }

    public static StructureDamage service() {
        return STRUCTURES.upgrades().damage();
    }
}
