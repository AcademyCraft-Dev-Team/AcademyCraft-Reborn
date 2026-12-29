package org.academy.api.client.render.vfxgraph.runtime;

import org.academy.api.client.render.graph.type.Value;
import org.academy.api.client.render.vfxgraph.GraphEffect;
import org.joml.Vector3fc;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** Changed-value bindings for parameters owned by an adapter, including graph hot reload. */
public final class EffectParameterCache {
    private final Map<String, Value> values = new HashMap<>();
    private @Nullable GraphEffect graph;
    private long writes;

    public boolean begin(GraphEffect graph) {
        if (this.graph == graph) return false;
        this.graph = Objects.requireNonNull(graph);
        values.clear();
        return true;
    }
    public void invalidate() { values.clear(); }
    public boolean putFloat(String id, float value) {
        var old = values.get(id);
        if (old instanceof Value.FloatVal(var scalar) && Float.floatToIntBits(scalar) == Float.floatToIntBits(value)) return false;
        put(id, Value.of(value));
        return true;
    }
    public boolean putInt(String id, int value) {
        if (values.get(id) instanceof Value.IntVal(var scalar) && scalar == value) return false;
        put(id, Value.of(value));
        return true;
    }
    public boolean putVec3(String id, Vector3fc value) {
        if (values.get(id) instanceof Value.Vec3Val(var x, var y, var z) && x == value.x() && y == value.y() && z == value.z()) return false;
        put(id, new Value.Vec3Val(value.x(), value.y(), value.z()));
        return true;
    }
    private void put(String id, Value value) {
        if (graph == null) throw new IllegalStateException("Call begin before binding parameters");
        values.put(id, value); graph.setLiveParam(id, value); writes++;
    }
    public long writeCount() { return writes; }
}
