package org.academy.api.common.structure;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static org.academy.AcademyCraft.STRUCTURES;

public final class StructureDirectControl {
    private static final Map<StructureRef, Lease> LEASES = new HashMap<>();
    private static final Map<StructureRef, Entity> ACTORS = new HashMap<>();

    private StructureDirectControl() {
    }

    public static Status acquire(ServerLevel host, StructureRef reference, Entity actor, UUID controlId) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(controlId, "controlId");
        if (!actor.isAlive() || actor.isRemoved() || actor.level() != host) return Status.UNAVAILABLE;
        var probe = STRUCTURES.controls().probeDirectControl(host, reference);
        synchronized (LEASES) {
            var standing = LEASES.get(reference);
            var status = decideAcquire(probe, standing, actor.getUUID(), controlId);
            if (status == Status.ACTIVE) {
                STRUCTURES.controls().activity(host.getServer(), reference);
                if (standing != null && !standing.controlId().equals(controlId))
                    STRUCTURES.controls().cancel(reference, standing.controlId());
                LEASES.put(reference, new Lease(actor.getUUID(), controlId, probe.runtimeId()));
                ACTORS.put(reference, actor);
            }
            return status;
        }
    }

    public static Status validate(ServerLevel host, StructureRef reference, Entity actor, UUID controlId) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(controlId, "controlId");
        var probe = STRUCTURES.controls().leaseProbe(host, reference);
        synchronized (LEASES) {
            var standing = LEASES.get(reference);
            var status = validateLease(LEASES, reference, probe, actor.getUUID(), controlId);
            if (!LEASES.containsKey(reference) && owns(standing, actor.getUUID(), controlId)) {
                ACTORS.remove(reference);
                STRUCTURES.controls().cancel(reference, controlId);
            }
            return status;
        }
    }

    static Status validateLease(Map<StructureRef, Lease> leases, StructureRef reference,
                                Probe probe, UUID actorId, UUID controlId) {
        var standing = leases.get(reference);
        var status = decideValidate(probe, standing, actorId, controlId);
        if (status != Status.ACTIVE && status != Status.OCCUPIED
                && owns(standing, actorId, controlId)) leases.remove(reference, standing);
        return status;
    }

    public static boolean occupied(StructureRef reference, UUID runtimeId) {
        synchronized (LEASES) {
            var lease = LEASES.get(reference);
            return lease != null && lease.runtimeId().equals(runtimeId);
        }
    }

    public static boolean matches(StructureRef reference, UUID actorId, UUID controlId, UUID runtimeId) {
        synchronized (LEASES) {
            var lease = LEASES.get(reference);
            return owns(lease, actorId, controlId) && lease.runtimeId().equals(runtimeId);
        }
    }

    public static void release(StructureRef reference, UUID controlId) {
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(controlId, "controlId");
        synchronized (LEASES) {
            var standing = LEASES.get(reference);
            if (standing != null && standing.controlId().equals(controlId)) {
                LEASES.remove(reference);
                ACTORS.remove(reference);
                STRUCTURES.controls().cancel(reference, controlId);
            }
        }
    }

    public static void tick(MinecraftServer server) {
        synchronized (LEASES) {
            for (var entry : Map.copyOf(ACTORS).entrySet()) {
                var reference = entry.getKey();
                var actor = entry.getValue();
                if (!(actor.level() instanceof ServerLevel host) || host.getServer() != server) continue;
                var lease = LEASES.get(reference);
                if (lease == null) {
                    ACTORS.remove(reference);
                    continue;
                }
                boolean disconnected = actor instanceof ServerPlayer player && player.hasDisconnected();
                if (actorLeaseEnded(actor.isAlive(), actor.isRemoved(), disconnected,
                        reference.dimension().equals(host.dimension().identifier()))) {
                    release(reference, lease.controlId());
                    continue;
                }
                boolean local = STRUCTURES.controls().isSubLevel(reference);
                if (local || !(STRUCTURES.controls().orienting(host, reference)
                        || STRUCTURES.controls().extracting(host, reference))) {
                    var probe = local ? STRUCTURES.controls().leaseProbe(host, reference) : STRUCTURES.controls().probeDirectControl(host, reference);
                    if (probeRevokesLease(probe, lease.runtimeId(), local)) release(reference, lease.controlId());
                }
            }
        }
    }

    static boolean actorLeaseEnded(boolean alive, boolean removed, boolean disconnected, boolean sameDimension) {
        return !alive || removed || disconnected || !sameDimension;
    }

    static boolean probeRevokesLease(Probe probe, UUID runtimeId, boolean local) {
        return probe.state() == Probe.State.READY ? !runtimeId.equals(probe.runtimeId()) : local;
    }

    public static boolean submit(ServerLevel host, StructureRef reference, Entity actor, UUID controlId,
                                 StructurePhysicsControl control) {
        return submit(host, reference, actor, controlId, control, false);
    }

    public static boolean submit(ServerLevel host, StructureRef reference, Entity actor, UUID controlId,
                                 StructurePhysicsControl control, boolean holdOrientation) {
        Objects.requireNonNull(control, "control");
        if (!actor.isAlive() || actor.isRemoved() || actor.level() != host
                || validate(host, reference, actor, controlId) != Status.ACTIVE) return false;
        if (STRUCTURES.controls().extracting(host, reference)) return false;
        return STRUCTURES.controls().submitDirectControl(host, reference, actor, controlId, control,
                holdOrientation);
    }

    public static boolean submit(ServerLevel host, StructureRef reference, Entity actor, UUID controlId,
                                 StructurePhysicsControl control, StructurePose holdPose) {
        Objects.requireNonNull(control, "control");
        Objects.requireNonNull(holdPose, "holdPose");
        if (!actor.isAlive() || actor.isRemoved() || actor.level() != host
                || validate(host, reference, actor, controlId) != Status.ACTIVE) return false;
        if (STRUCTURES.controls().extracting(host, reference)) return false;
        return STRUCTURES.controls().submitDirectControl(host, reference, actor, controlId, control, holdPose);
    }

    public static void clearAll() {
        synchronized (LEASES) {
            for (var entry : LEASES.entrySet())
                STRUCTURES.controls().cancel(entry.getKey(), entry.getValue().controlId());
            LEASES.clear();
            ACTORS.clear();
        }
    }

    static Status decideAcquire(Probe probe, @Nullable Lease standing, UUID actorId, UUID controlId) {
        if (probe.state() == Probe.State.UNAVAILABLE) return Status.UNAVAILABLE;
        if (standing != null) {
            if (!standing.actorId().equals(actorId)) return Status.OCCUPIED;
            if (probe.state() == Probe.State.OCCUPIED) return Status.OCCUPIED;
            if (standing.controlId().equals(controlId) && !standing.runtimeId().equals(probe.runtimeId())) {

                return Status.UNAVAILABLE;
            }
        }
        if (probe.state() == Probe.State.OCCUPIED) return Status.OCCUPIED;
        return Status.ACTIVE;
    }

    static boolean owns(@Nullable Lease standing, UUID actorId, UUID controlId) {
        return standing != null && standing.actorId().equals(actorId)
                && standing.controlId().equals(controlId);
    }

    static Status decideValidate(Probe probe, @Nullable Lease standing, UUID actorId, UUID controlId) {
        if (probe.state() == Probe.State.UNAVAILABLE) return Status.UNAVAILABLE;
        if (standing == null
                || !standing.actorId().equals(actorId)
                || !standing.controlId().equals(controlId)) {
            return Status.UNAVAILABLE;
        }
        if (probe.state() == Probe.State.OCCUPIED) return Status.OCCUPIED;
        if (!standing.runtimeId().equals(probe.runtimeId())) return Status.UNAVAILABLE;
        return Status.ACTIVE;
    }

    public enum Status {
        ACTIVE, OCCUPIED, UNAVAILABLE
    }

    public record Probe(State state, @Nullable UUID runtimeId, String detail) {
        public Probe {
            Objects.requireNonNull(state, "state");
            detail = Objects.toString(detail, "");
        }

        public static Probe ready(UUID runtimeId) {
            return new Probe(State.READY, Objects.requireNonNull(runtimeId, "runtimeId"), "ready");
        }

        public static Probe occupied(String detail) {
            return new Probe(State.OCCUPIED, null, detail);
        }

        public static Probe unavailable(String detail) {
            return new Probe(State.UNAVAILABLE, null, detail);
        }

        public enum State {
            READY, OCCUPIED, UNAVAILABLE
        }
    }

    public record Lease(UUID actorId, UUID controlId, UUID runtimeId) {
        public Lease {
            Objects.requireNonNull(actorId, "actorId");
            Objects.requireNonNull(controlId, "controlId");
            Objects.requireNonNull(runtimeId, "runtimeId");
        }
    }
}
