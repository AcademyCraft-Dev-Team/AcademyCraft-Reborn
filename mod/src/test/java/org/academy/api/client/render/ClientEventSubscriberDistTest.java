package org.academy.api.client.render;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.EventBusSubscriber;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

class ClientEventSubscriberDistTest {
    @Test
    void renderPipelineSubscribersAreClientOnly() {
        var annotation = Render.RenderPipelines.class.getAnnotation(EventBusSubscriber.class);
        assertArrayEquals(new Dist[]{Dist.CLIENT}, annotation.value());
    }
}
