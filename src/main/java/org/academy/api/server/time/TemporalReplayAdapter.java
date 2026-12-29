package org.academy.api.server.time;

import net.minecraft.world.entity.Entity;
import org.jspecify.annotations.Nullable;

/**
 * Opt-in WORLD replay for one independent, reversible piece of an entity's state.
 * Callbacks run synchronously on the server thread. Do not control timelines, advance
 * simulation, or include inventory, transactions, other entities or external effects.
 */
public interface TemporalReplayAdapter {
    int MAX_SAMPLE_BYTES = 4096;

    /**
     * A deterministic representation of the current value, or null to leave a gap.
     * The service copies retained bytes. This read must be free of side effects and cheap.
     */
    byte @Nullable [] capture(Entity entity);

    /**
     * Restore an isolated copy of the earlier value and synchronize your own clients.
     * Called only for a change whose later value still matches. Return false without
     * making a change to refuse this and older writes for the current rewind.
     */
    boolean restore(Entity entity, byte[] value);

    /** Close on the registering mod's server thread. Existing recordings stop calling this adapter. */
    interface Registration extends AutoCloseable {
        @Override void close();
    }
}
