package org.academy.nativebridge.msdf;

import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.freetype.FT_Vector;

import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MsdfGeneratorTest {
    @Test
    void loadsBundledNativeLibrary() throws Exception {
        assertSame(MsdfGenerator.class, Class.forName(MsdfGenerator.class.getName(), true, MsdfGenerator.class.getClassLoader()));
    }

    @Test
    void generatesMsdfFromLwjglOutlineMemory() {
        ByteBuffer points = MemoryUtil.memCalloc(3 * FT_Vector.SIZEOF);
        ByteBuffer tags = MemoryUtil.memCalloc(3);
        var contours = MemoryUtil.memAllocShort(1);
        ByteBuffer pixels = MemoryUtil.memCalloc(8 * 8 * 4);
        try {
            var vectors = FT_Vector.create(MemoryUtil.memAddress(points), 3);
            vectors.get(0).set(0, 0);
            vectors.get(1).set(6, 0);
            vectors.get(2).set(0, 6);
            tags.put(0, (byte) 1);
            tags.put(1, (byte) 1);
            tags.put(2, (byte) 1);
            contours.put(0, (short) 2);
            assertTrue(MsdfGenerator.generate(
                    MemoryUtil.memAddress(points), 3, MemoryUtil.memAddress(tags),
                    MemoryUtil.memAddress(contours), 1, 8, 8, 1.0, 0.0, 0.0, 2.0, true, pixels));
            boolean painted = false;
            for (int i = 0; i < 64; i++) {
                if (pixels.get(i * 4) != 0 || pixels.get(i * 4 + 1) != 0 || pixels.get(i * 4 + 2) != 0) {
                    painted = true;
                }
                assertEquals(255, pixels.get(i * 4 + 3) & 0xFF);
            }
            assertTrue(painted);
        } finally {
            MemoryUtil.memFree(points);
            MemoryUtil.memFree(tags);
            MemoryUtil.memFree(contours);
            MemoryUtil.memFree(pixels);
        }
    }
}
