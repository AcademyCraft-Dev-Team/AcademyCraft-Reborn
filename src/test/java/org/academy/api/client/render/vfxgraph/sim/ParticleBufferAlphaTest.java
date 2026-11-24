package org.academy.api.client.render.vfxgraph.sim;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ParticleBufferAlphaTest {
    @Test
    void scaleAlphaAlsoScalesTheStartValueUsedByLifetimeCurves() {
        var buffer = new ParticleBuffer();
        int particle = buffer.spawn();
        buffer.setColor(particle, 1f, 1f, 1f, 0.8f);

        buffer.scaleAlpha(particle, 0.5f);

        assertEquals(0.4f, buffer.alpha(particle), 1e-6f);
        assertEquals(0.4f, buffer.startAlpha(particle), 1e-6f,
                "life_alpha rebuilds alpha from startAlpha, so scaling must reach both");
    }

    @Test
    void setAlphaLeavesTheStartValueUntouched() {
        var buffer = new ParticleBuffer();
        int particle = buffer.spawn();
        buffer.setColor(particle, 1f, 1f, 1f, 0.8f);

        buffer.setAlpha(particle, 0.3f);

        assertEquals(0.3f, buffer.alpha(particle), 1e-6f);
        assertEquals(0.8f, buffer.startAlpha(particle), 1e-6f);
    }
}
