package org.academy.api.server.entity;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import org.academy.internal.server.entity.EntityVitalTransferRuntime;

/** Preserves source-owned suppression leases while vanilla replaces a cross-dimensional entity. */
public final class EntityVitalTransfers {
    private EntityVitalTransfers() {}

    public interface Scope extends AutoCloseable {
        @Override void close();
    }

    /** Server-thread, synchronous scope around one admitted transfer and its verified rollback. */
    public static Scope begin(LivingEntity subject, ServerLevel destination) {
        return EntityVitalTransferRuntime.begin(subject, destination);
    }
}
