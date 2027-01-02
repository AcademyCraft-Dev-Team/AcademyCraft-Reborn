package org.academy.internal.common.structure.transaction;

import java.util.*;

public final class CaptureCheckpointPolicy {
    private CaptureCheckpointPolicy() {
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

    public record Body(UUID id, boolean removed, boolean massValid) {
        public Body {
            Objects.requireNonNull(id, "id");
        }
    }
}
