package org.academy.internal.common.structure.transaction;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public final class CaptureCheckpointPolicy {
    private CaptureCheckpointPolicy() {}

    public record Body(UUID id, boolean removed, boolean massValid) {
        public Body {
            Objects.requireNonNull(id, "id");
        }
    }

    public static List<UUID> invalidBodies(UUID protectedTarget, List<Body> bodies) {
        Objects.requireNonNull(protectedTarget, "protectedTarget");
        Objects.requireNonNull(bodies, "bodies");
        var pruned = new ArrayList<UUID>();
        var seen = new HashSet<UUID>();
        for (var body : bodies) {
            if (body.id().equals(protectedTarget) || !seen.add(body.id())) continue;
            if (body.removed() || !body.massValid()) pruned.add(body.id());
        }
        return List.copyOf(pruned);
    }
}
