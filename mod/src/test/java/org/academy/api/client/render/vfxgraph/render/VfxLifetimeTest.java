package org.academy.api.client.render.vfxgraph.render;

import net.minecraft.resources.ResourceLocation;
import org.academy.api.client.render.state.ChunkSectionLayer;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.stream.IntStream;
import static org.junit.jupiter.api.Assertions.*;

class VfxLifetimeTest {
    @Test
    void equivalentDescriptorsSurviveInstanceChanges() {
        var s = RenderSpec.DEFAULT;
        var colored = new RenderSpec(s.geometry(), s.blend(), s.vertexShader(), s.fragmentShader(),
                null, null, "", s.arc(), 2, null, 0.3f, s.topology(), s.scale(),
                new RenderSpec.Color(0.3f, 0.4f, 0.5f, 1), s.curveStrip());
        var shader = new RenderSpec(s.geometry(), s.blend(),
                ResourceLocation.fromNamespaceAndPath("other", s.vertexShader().getPath()), s.fragmentShader(), null, "", s.arc());
        var normal = VfxGraphRenderer.descriptorFor(s, false);
        assertSame(normal, VfxGraphRenderer.descriptorFor(colored, false));
        assertNotSame(normal, VfxGraphRenderer.descriptorFor(s, true));
        assertNotSame(normal, VfxGraphRenderer.descriptorFor(shader, false));
        assertSame(VfxGraphRenderer.arcTubePipeline(s, true), VfxGraphRenderer.arcTubePipeline(colored, true));
        assertNotSame(VfxGraphRenderer.arcTubePipeline(s, true), VfxGraphRenderer.arcTubePipeline(s, false));
        assertSame(VfxGraphRenderer.distortionPipeline(s), VfxGraphRenderer.distortionPipeline(colored));
        assertSame(VfxGraphRenderer.screenFlashPipeline(s), VfxGraphRenderer.screenFlashPipeline(colored));
        assertNotSame(VfxGraphRenderer.blockMeshPipeline(s, ChunkSectionLayer.CUTOUT),
                VfxGraphRenderer.blockMeshPipeline(s, ChunkSectionLayer.TRANSLUCENT));
    }

    @Test
    void allocationFailureRollsBackInReverseEvenWhenClosingFails() {
        for (int n = 0; n < 24; n++) {
            var released = new ArrayList<Integer>();
            var resources = new VfxResources();
            int count = n;
            assertThrows(IllegalArgumentException.class, () -> {
                try (resources) {
                    for (int i = 0; i < count; i++) {
                        int id = i;
                        resources.own((AutoCloseable) () -> {
                            released.add(id);
                            if (id == 1) throw new IllegalStateException();
                        });
                    }
                    throw new IllegalArgumentException();
                }
            });
            resources.close();
            assertEquals(IntStream.range(0, count).map(i -> count - 1 - i).boxed().toList(), released);
        }
    }
}
