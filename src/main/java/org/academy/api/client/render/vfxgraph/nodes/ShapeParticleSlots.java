package org.academy.api.client.render.vfxgraph.nodes;

import org.academy.api.client.render.vfxgraph.sim.ParticleBuffer;
import org.academy.api.client.render.vfxgraph.sim.SimContext;

import java.util.Arrays;
import java.util.HashMap;

public final class ShapeParticleSlots {
    private final int[] indices;
    private final float[] seeds;
    private final HashMap<Float, Integer> owned = new HashMap<>();

    public ShapeParticleSlots(int count) {
        indices = new int[count];
        Arrays.fill(indices, -1);
        seeds = new float[count];
    }

    public int index(int ordinal) {
        return indices[ordinal];
    }

    public void clear(ParticleBuffer buffer) {
        for (int i = buffer.count() - 1; i >= 0; i--) {
            if (owned.containsKey(buffer.seed(i))) buffer.kill(i);
        }
        owned.clear();
        Arrays.fill(indices, -1);
    }

    public void update(ParticleBuffer buffer, SimContext context) {
        boolean unchanged = true;
        for (int ordinal = 0; ordinal < indices.length; ordinal++) {
            int index = indices[ordinal];
            if (index < 0 || index >= buffer.count() || buffer.seed(index) != seeds[ordinal]) {
                unchanged = false;
                break;
            }
        }
        if (unchanged) return;
        Arrays.fill(indices, -1);
        for (int i = 0; i < buffer.count(); i++) {
            var ordinal = owned.get(buffer.seed(i));
            if (ordinal != null) indices[ordinal] = i;
        }
        owned.entrySet().removeIf(entry -> indices[entry.getValue()] < 0);
        int start = buffer.count();
        for (int i = 0; i < indices.length; i++) {
            if (indices[i] >= 0) continue;
            if (buffer.remainingSpawns() == 0) break;
            indices[i] = buffer.spawn();
            seeds[i] = buffer.seed(indices[i]);
            owned.put(buffer.seed(indices[i]), i);
        }
        context.emitBatch(start, buffer.count());
    }
}
