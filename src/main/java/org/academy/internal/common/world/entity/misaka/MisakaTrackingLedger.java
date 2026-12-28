package org.academy.internal.common.world.entity.misaka;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Pure protocol state. Transport provenance and world-instance checks belong to the caller. */
public final class MisakaTrackingLedger {
    private UUID session;
    private long sequence;
    private final Map<Integer, Lease> leases = new HashMap<>();

    public boolean start(UUID session, int id, UUID uuid, long generation, long sequence) {
        if (isInvalidSequence(session, sequence) || generation <= 0) return false;
        Lease previous = leases.get(id);
        if (previous != null && generation <= previous.generation()) return false;
        this.session = session;
        this.sequence = sequence;
        leases.put(id, new Lease(uuid, generation));
        return true;
    }

    public boolean stop(UUID session, int id, UUID uuid, long generation, long sequence) {
        if (isInvalidSequence(session, sequence)) return false;
        Lease previous = leases.get(id);
        if (previous == null || !previous.uuid().equals(uuid) || previous.generation() != generation) return false;
        this.sequence = sequence;
        leases.remove(id);
        return true;
    }

    public boolean contains(int id, UUID uuid, long generation) {
        Lease lease = leases.get(id);
        return lease != null && lease.uuid().equals(uuid) && lease.generation() == generation;
    }

    private boolean isInvalidSequence(UUID session, long sequence) {
        return session == null || sequence <= 0 || sequence <= this.sequence
                || (this.session != null && !this.session.equals(session));
    }

    public void clear() {
        session = null;
        sequence = 0;
        leases.clear();
    }

    public void clearWorld() {
        leases.clear();
    }

    private record Lease(UUID uuid, long generation) {
    }
}
