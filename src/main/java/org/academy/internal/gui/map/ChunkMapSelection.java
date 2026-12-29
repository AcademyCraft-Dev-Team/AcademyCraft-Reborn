package org.academy.internal.gui.map;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.academy.api.common.ability.program.ProgramStructureReference;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapSelection;
import org.jspecify.annotations.Nullable;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** The map draft. Neither side depends on the current viewport or its cached markers. */
public final class ChunkMapSelection {
    private static final Source EMPTY = new Source(null, Set.of());
    private static final int MAX_BLOCK_CHUNKS = 9;

    public static int blockLimit(int configuredLimit) {
        return Math.clamp(configuredLimit, 1, MAX_BLOCK_CHUNKS);
    }

    public enum Edit {
        REPLACE, TOGGLE, UNION, SUBTRACT
    }

    public enum Rejection {
        WRONG_DIMENSION, COUNT, SPAN
    }

    /** A gesture's modifiers are fixed at mouse-down; only its endpoint can change. */
    public enum SourceGesture {
        REPLACE, CONTROL, SUBTRACT;

        public Candidate candidate(Source original, ResourceKey<Level> dimension, ChunkPos from, ChunkPos to,
                                   boolean dragged, int limit) {
            var edit = switch (this) {
                case REPLACE -> Edit.REPLACE;
                case CONTROL -> dragged ? Edit.UNION : Edit.TOGGLE;
                case SUBTRACT -> Edit.SUBTRACT;
            };
            if (this == SUBTRACT && !dragged) return new Candidate(original, original, null);
            return ChunkMapSelection.candidate(original, dimension, edit, from, dragged ? to : from, limit);
        }
    }

    public record Source(ResourceKey<Level> dimension, Set<ChunkPos> chunks) {
        public Source {
            chunks = Set.copyOf(chunks);
        }
    }

    public record Anchor(ResourceKey<Level> dimension, ChunkPos chunk) {
        public @Nullable ChunkLeapSelection place(@Nullable ChunkLeapSelection shape) {
            return shape == null ? null : shape.anchoredAt(dimension, chunk);
        }
    }

    public record Candidate(Source original, Source replacement, Rejection rejection) {
        public boolean valid() {
            return rejection == null;
        }
    }

    /** UUID is authoritative for ordinary entities; structures use their advertised runtime reference. */
    public record EntitySource(ResourceKey<Level> dimension, UUID uuid, ProgramStructureReference structure,
                               int markerId, int typeId, int x, int z) {
        public boolean matches(UUID markerUuid, @Nullable ProgramStructureReference markerStructure) {
            return structure == null ? uuid != null && markerStructure == null && uuid.equals(markerUuid)
                    : structure.equals(markerStructure);
        }
    }

    public record EntityTarget(ResourceKey<Level> dimension, int x, int z) {
    }

    public record EntityDraft(EntitySource source, EntityTarget target) {
        public boolean acceptsDimension(ResourceKey<Level> dimension) {
            return source != null && (source.structure() == null || source.dimension().equals(dimension));
        }
    }

    private Source source = EMPTY;
    private Anchor target;
    private EntityDraft entity = new EntityDraft(null, null);

    public Source source() {
        return source;
    }

    public Anchor target() {
        return target;
    }

    public EntityDraft entity() {
        return entity;
    }

    public static ChunkLeapSelection wireShape(Source source) {
        // candidate() has already checked the limits that ChunkLeapSelection.of would silently truncate.
        return source.chunks().isEmpty() ? null : ChunkLeapSelection.of(source.dimension(), source.chunks());
    }

    /** Pure computation used on drag preview and release. Rejected changes leave the whole draft intact. */
    public static Candidate candidate(Source original, ResourceKey<Level> dimension, Edit edit,
                                      ChunkPos from, ChunkPos to, int configuredLimit) {
        if (original.dimension() != null && !original.dimension().equals(dimension)) {
            return rejected(original, Rejection.WRONG_DIMENSION);
        }
        var limit = blockLimit(configuredLimit);
        var minX = Math.min(from.x(), to.x());
        var minZ = Math.min(from.z(), to.z());
        var maxX = Math.max(from.x(), to.x());
        var maxZ = Math.max(from.z(), to.z());
        var chunks = edit == Edit.REPLACE ? new HashSet<ChunkPos>() : new HashSet<>(original.chunks());
        switch (edit) {
            case TOGGLE -> {
                if (!chunks.remove(from)) chunks.add(from);
            }
            case SUBTRACT -> chunks.removeIf(chunk -> chunk.x() >= minX && chunk.x() <= maxX
                    && chunk.z() >= minZ && chunk.z() <= maxZ);
            case REPLACE, UNION -> {
                var dx = (long) maxX - minX;
                var dz = (long) maxZ - minZ;
                if (dx > ChunkLeapSelection.MAX_OFFSET || dz > ChunkLeapSelection.MAX_OFFSET) {
                    return rejected(original, Rejection.SPAN);
                }
                if ((dx + 1) * (dz + 1) > limit) return rejected(original, Rejection.COUNT);
                for (var z = 0; z <= dz; z++) {
                    for (var x = 0; x <= dx; x++) chunks.add(new ChunkPos(minX + x, minZ + z));
                }
            }
        }
        if (chunks.size() > limit) return rejected(original, Rejection.COUNT);
        if (chunks.isEmpty()) return new Candidate(original, EMPTY, null);

        var lowX = Integer.MAX_VALUE;
        var lowZ = Integer.MAX_VALUE;
        var highX = Integer.MIN_VALUE;
        var highZ = Integer.MIN_VALUE;
        for (var chunk : chunks) {
            lowX = Math.min(lowX, chunk.x());
            lowZ = Math.min(lowZ, chunk.z());
            highX = Math.max(highX, chunk.x());
            highZ = Math.max(highZ, chunk.z());
        }
        if ((long) highX - lowX > ChunkLeapSelection.MAX_OFFSET
                || (long) highZ - lowZ > ChunkLeapSelection.MAX_OFFSET) return rejected(original, Rejection.SPAN);
        return new Candidate(original, new Source(dimension, chunks), null);
    }

    private static Candidate rejected(Source original, Rejection reason) {
        return new Candidate(original, original, reason);
    }

    /** Applies the exact candidate seen in preview, but never to a different source snapshot. */
    public boolean apply(Candidate candidate) {
        if (candidate.valid() && candidate.original() == source && !source.equals(candidate.replacement())) {
            source = candidate.replacement();
            return true;
        }
        return false;
    }

    public boolean setTarget(Anchor next) {
        if (source.chunks().isEmpty() || next.equals(target)) return false;
        target = next;
        return true;
    }

    public void selectEntity(EntitySource source) {
        entity = new EntityDraft(source, null);
    }

    public boolean setEntityTarget(EntityTarget target) {
        if (!entity.acceptsDimension(target.dimension()) || target.equals(entity.target())) return false;
        entity = new EntityDraft(entity.source(), target);
        return true;
    }

    public void clear() {
        source = EMPTY;
        target = null;
        selectEntity(null);
    }
}
