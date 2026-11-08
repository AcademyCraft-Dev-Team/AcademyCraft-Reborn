package org.academy.api.client.render.cut;

import java.util.List;
import java.util.Objects;

/** Component IDs identify independent closed solids, not model bones or material layers. */
public record CutTriangle(int materialId, int componentId, CutVertex a, CutVertex b, CutVertex c) {
    public CutTriangle {
        Objects.requireNonNull(a, "a");
        Objects.requireNonNull(b, "b");
        Objects.requireNonNull(c, "c");
    }

    public List<CutVertex> vertices() {
        return List.of(a, b, c);
    }
}
