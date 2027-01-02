package org.academy.api.client.render.vfxgraph.sim;

import java.util.BitSet;

public final class TrailSampler implements SimNode {
    private final BitSet layers = new BitSet();

    public TrailSampler() {
    }

    public TrailSampler(byte filter) {
        if (filter == -1) layers.set(0, 256);
        else layers.set(Byte.toUnsignedInt(filter));
    }

    void include(TrailSampler other) {
        layers.or(other.layers);
    }

    @Override
    public void step(ParticleBuffer buffer, SimContext context) {
        if (layers.isEmpty() || !(context.dt() > 0)) return;
        for (int i = 0; i < buffer.count(); i++) {
            if (layers.get(Byte.toUnsignedInt(buffer.layer(i)))) {
                buffer.pushTrail(i, buffer.positionX(i), buffer.positionY(i), buffer.positionZ(i));
            }
        }
    }
}
