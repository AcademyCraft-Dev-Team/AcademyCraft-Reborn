package org.academy.api.client.render.vfxgraph.sim;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParticleBufferTest {
    @Test
    void trailWrapsAndSurvivesGrowthSwapAndIndependentSnapshots() {
        var buffer = new ParticleBuffer(1);
        int first = buffer.spawn();
        assertEquals(0, buffer.trailSize(first));
        buffer.pushTrail(first, -1, -2, -3);
        int second = buffer.spawn();
        assertEquals(-3, buffer.trailZ(first, 0));
        for (int k = 0; k < 19; k++) buffer.pushTrail(second, k, k + 20, k + 40);
        buffer.kill(first);
        var saved = buffer.snapshot();
        buffer.pushTrail(first, 90, 91, 92);
        assertEquals(90, buffer.trailX(first, 0));
        assertEquals(18, buffer.trailX(first, 1));
        assertEquals(ParticleBuffer.TRAIL_LENGTH, saved.trailSize(0));
        for (int k = 0; k < ParticleBuffer.TRAIL_LENGTH; k++) {
            assertEquals(18 - k, saved.trailX(0, k));
            assertEquals(38 - k, saved.trailY(0, k));
            assertEquals(58 - k, saved.trailZ(0, k));
        }
        int reused = buffer.spawn();
        assertEquals(0, buffer.trailSize(reused));
        buffer.kill(first);
        assertEquals(0, buffer.trailSize(first));
        buffer.pushTrail(first, 7, 8, 9);
        assertEquals(1, buffer.trailSize(first));
        assertEquals(9, buffer.trailZ(first, 0));
    }

    @Test
    void lateSurfaceDataPreservesDefaultsAndFollowsParticles() {
        var buffer = new ParticleBuffer(2);
        buffer.spawn();
        int source = buffer.spawn();
        var plain = buffer.snapshot();
        buffer.setSurfaceDetail(source, 2);
        buffer.setSurfaceNormal(source, 1, 2, 3);
        buffer.setSurfaceClipPlane(source, 4, 5, 6, 7);
        buffer.setSurfacePenetration(source, .25f);
        assertEquals(1, buffer.surfaceNormalZ(0));
        assertEquals(1, buffer.surfaceClipW(0));
        assertEquals(1, plain.surfaceNormalZ(source));
        assertEquals(1, plain.surfaceClipW(source));
        assertEquals(0, plain.surfaceDetail(source));
        int grown = buffer.spawn();
        assertEquals(1, buffer.surfaceNormalZ(grown));
        assertEquals(1, buffer.surfaceClipW(grown));
        buffer.kill(grown);
        buffer.kill(0);
        var saved = buffer.snapshot();
        buffer.setSurfaceNormal(0, 0, 0, 0);
        buffer.setSurfaceClipPlane(0, 0, 0, 0, 0);
        buffer.setSurfacePenetration(0, 0);
        buffer.setSurfaceDetail(0, 0);
        assertEquals(1, saved.surfaceNormalX(0));
        assertEquals(2, saved.surfaceNormalY(0));
        assertEquals(3, saved.surfaceNormalZ(0));
        assertEquals(4, saved.surfaceClipX(0));
        assertEquals(5, saved.surfaceClipY(0));
        assertEquals(6, saved.surfaceClipZ(0));
        assertEquals(7, saved.surfaceClipW(0));
        assertEquals(.25f, saved.surfacePenetration(0));
        assertEquals(2, saved.surfaceDetail(0));
        int reused = buffer.spawn();
        assertEquals(1, buffer.surfaceNormalZ(reused));
        assertEquals(1, buffer.surfaceClipW(reused));
        assertEquals(0, buffer.surfaceDetail(reused));
        assertEquals(0, buffer.surfacePenetration(reused));
    }

    @Test
    void spawnGrowsCapacity() {
        var buffer = new ParticleBuffer(4);
        for (var i = 0; i < 100; i++) {
            buffer.spawn();
        }
        assertEquals(100, buffer.count());
        assertTrue(buffer.capacity() >= 100);
    }

    @Test
    void killSwapRemovesPreservingSurvivors() {
        var buffer = new ParticleBuffer();
        var a = buffer.spawn();
        var b = buffer.spawn();
        var c = buffer.spawn();

        buffer.setPosition(a, 1f, 0f, 0f);
        buffer.setPosition(b, 2f, 0f, 0f);
        buffer.setPosition(c, 3f, 0f, 0f);

        buffer.kill(a);

        assertEquals(2, buffer.count());
        // 末位 (c) 移入 a 槽，b 保留
        assertEquals(3f, buffer.positionX(0));
        assertEquals(2f, buffer.positionX(1));
    }

    @Test
    void accessorsRoundTrip() {
        var buffer = new ParticleBuffer();
        var i = buffer.spawn();
        buffer.setPosition(i, 1f, 2f, 3f);
        buffer.setVelocity(i, 4f, 5f, 6f);
        buffer.setColor(i, 0.1f, 0.2f, 0.3f, 0.4f);
        buffer.setSize(i, 0.5f);
        buffer.setLifetime(i, 2f);
        buffer.setAge(i, 1f);

        assertEquals(1f, buffer.positionX(i));
        assertEquals(6f, buffer.velocityZ(i));
        assertEquals(0.4f, buffer.alpha(i));
        assertEquals(0.5f, buffer.startSize(i));
        assertEquals(2f, buffer.lifetime(i));
    }

    @Test
    void layerDefaultsToFireAndSurvivesSwapRemove() {
        var buffer = new ParticleBuffer();
        var a = buffer.spawn();
        var b = buffer.spawn();
        assertEquals((byte) 0, buffer.layer(a));
        buffer.setLayer(b, (byte) 1);
        assertEquals((byte) 1, buffer.layer(b));

        // swap-remove 后 layer 跟随粒子
        buffer.kill(a);
        assertEquals((byte) 1, buffer.layer(0));
    }
}
