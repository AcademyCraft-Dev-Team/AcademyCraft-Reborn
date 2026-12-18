package org.academy.internal.common.structure.upgrade.control;

import org.academy.api.common.structure.upgrade.StructureExtraction;
import org.jspecify.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public final class CapturePlanRegistry {
    public static final int MAX_ENTRIES = 64;

    public enum Outcome { READY, MISSING, EXPIRED, DENIED, CONFLICT, REPEATED }

    public enum Registration { REGISTERED, CAPACITY }

    public record Lookup(Outcome outcome, @Nullable Entry entry) {
        public Lookup {
            Objects.requireNonNull(outcome, "outcome");
            if ((outcome == Outcome.READY) != (entry != null)) {
                throw new IllegalArgumentException("Only a ready lookup carries an entry");
            }
        }

        static Lookup of(Outcome outcome, @Nullable Entry entry) {
            return new Lookup(outcome, entry);
        }
    }

    public record Bind(Outcome outcome, StructureExtraction.@Nullable Plan plan) {
        public Bind {
            Objects.requireNonNull(outcome, "outcome");
            if ((outcome == Outcome.READY || outcome == Outcome.REPEATED) != (plan != null)) {
                throw new IllegalArgumentException("Only a bound or repeated outcome carries a plan");
            }
        }

        static Bind of(Outcome outcome, StructureExtraction.@Nullable Plan plan) {
            return new Bind(outcome, plan);
        }
    }

    public static final class Entry {
        private final StructureExtraction.CapturePlan preview;
        private final CaptureSourceSnapshot source;
        private long expiresAt;
        private StructureExtraction.@Nullable Plan bound;
        private @Nullable UUID captureOperationId;

        private Entry(StructureExtraction.CapturePlan preview, CaptureSourceSnapshot source) {
            this.preview = preview;
            this.source = source;
            this.expiresAt = preview.expiresAtGameTime();
        }

        public StructureExtraction.CapturePlan preview() {
            return preview;
        }

        public CaptureSourceSnapshot source() {
            return source;
        }

        public Optional<UUID> captureOperationId() {
            return Optional.ofNullable(captureOperationId);
        }

        public long expiresAt() {
            return expiresAt;
        }

        public boolean bound() {
            return bound != null;
        }

        public Optional<StructureExtraction.Plan> boundPlan() {
            return Optional.ofNullable(bound);
        }
    }

    private final Map<UUID, Entry> entries = new LinkedHashMap<>();

    public synchronized Registration register(StructureExtraction.CapturePlan plan, CaptureSourceSnapshot source,
                                              long now) {
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(source, "source");
        if (!plan.sourceContentDigest().equals(source.digest())) {
            throw new IllegalArgumentException("Preview digest does not match its source snapshot");
        }
        requireTick(now);
        sweep(now);
        if (entries.containsKey(plan.planId())) return Registration.REGISTERED;
        if (entries.size() >= MAX_ENTRIES) return Registration.CAPACITY;
        entries.put(plan.planId(), new Entry(plan, source));
        return Registration.REGISTERED;
    }

    public synchronized Lookup resolve(UUID planId, UUID actorId, long now) {
        Objects.requireNonNull(planId, "planId");
        Objects.requireNonNull(actorId, "actorId");
        requireTick(now);
        var entry = entries.get(planId);
        if (entry == null) return Lookup.of(Outcome.MISSING, null);
        if (now > entry.expiresAt) {
            entries.remove(planId);
            return Lookup.of(Outcome.EXPIRED, null);
        }
        if (!entry.preview.actorId().equals(actorId)) return Lookup.of(Outcome.DENIED, null);
        return Lookup.of(Outcome.READY, entry);
    }

    public synchronized Bind bind(UUID actorId, StructureExtraction.Plan plan, UUID captureOperationId,
                                  long now) {
        Objects.requireNonNull(actorId, "actorId");
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(captureOperationId, "captureOperationId");
        requireTick(now);
        var entry = entries.get(plan.planId());
        if (entry == null) return Bind.of(Outcome.MISSING, null);
        if (now > entry.expiresAt) {
            entries.remove(plan.planId());
            return Bind.of(Outcome.EXPIRED, null);
        }
        var preview = entry.preview;
        if (!preview.actorId().equals(actorId)
                || !preview.request().controlId().equals(plan.request().controlId())
                || !preview.hostDimension().equals(plan.reference().dimension())
                || plan.request().sourceKind() != StructureExtraction.SourceKind.NEW_CAPTURE) {
            return Bind.of(Outcome.DENIED, null);
        }
        if (entry.bound != null) {
            boolean identical = captureOperationId.equals(entry.captureOperationId)
                    && entry.bound.reference().equals(plan.reference())
                    && entry.bound.runtimeId().equals(plan.runtimeId())
                    && entry.bound.contentRevision() == plan.contentRevision()
                    && entry.bound.poseRevision() == plan.poseRevision()
                    && entry.bound.terrainRevision() == plan.terrainRevision()
                    && entry.bound.request().equals(plan.request())
                    && entry.bound.worldPath().equals(plan.worldPath());
            return identical ? Bind.of(Outcome.REPEATED, entry.bound) : Bind.of(Outcome.CONFLICT, null);
        }
        entry.bound = plan;
        entry.captureOperationId = captureOperationId;
        entry.expiresAt = Math.max(entry.expiresAt, plan.expiresAtGameTime());
        return Bind.of(Outcome.READY, plan);
    }

    public synchronized void sweep(long now) {
        requireTick(now);
        entries.values().removeIf(entry -> now > entry.expiresAt);
    }

    public synchronized void clear() {
        entries.clear();
    }

    public synchronized int size() {
        return entries.size();
    }

    private static void requireTick(long tick) {
        if (tick < 0) throw new IllegalArgumentException("Game time cannot be negative");
    }
}
