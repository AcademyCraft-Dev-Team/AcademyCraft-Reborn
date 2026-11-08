package org.academy.api.client.render.cut;

import java.util.List;

/** A detached geometry snapshot. It holds no entity, mutable model, texture or GPU resource. */
public record CutMesh(List<CutTriangle> triangles) {
    public static final CutMesh EMPTY = new CutMesh(List.of());

    public CutMesh {
        triangles = List.copyOf(triangles);
    }

    public boolean isEmpty() {
        return triangles.isEmpty();
    }
}
