package org.academy.api.client.render.cut;

import java.util.List;

public record CutMesh(List<CutTriangle> triangles) {
    public static final CutMesh EMPTY = new CutMesh(List.of());

    public CutMesh {
        triangles = List.copyOf(triangles);
    }

    public boolean isEmpty() {
        return triangles.isEmpty();
    }
}
