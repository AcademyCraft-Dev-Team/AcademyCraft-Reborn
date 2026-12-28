package org.academy.api.client.render;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.EventBusSubscriber;
import org.academy.api.client.render.gpu.Graphics;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

class ClientEventSubscriberDistTest {
    @Test
    void renderPipelineSubscribersAreClientOnly() {
        var annotation = Graphics.class.getAnnotation(EventBusSubscriber.class);
        assertArrayEquals(new Dist[]{Dist.CLIENT}, annotation.value());
    }
}
