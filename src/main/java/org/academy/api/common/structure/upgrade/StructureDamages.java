package org.academy.api.common.structure.upgrade;

import org.academy.internal.common.structure.upgrade.damage.LiveStructureDamage;

/** Shared host/structure region damage for skills and precision actions. Server thread only. */
public final class StructureDamages {
    private StructureDamages() {}
    public static StructureDamage service() {
        return LiveStructureDamage.INSTANCE;
    }
}
