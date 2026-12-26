package org.academy.api.client.gui.text.glyph.msdf;

import org.academy.nativebridge.msdf.MsdfGenerator;
import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.freetype.FT_Face;
import org.lwjgl.util.freetype.FreeType;

import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MsdfGeneratorIntegrationTest {
    @Test
    void rasterizesLwjglFreetypeOutline() throws Exception {
        assertRasterized("/assets/academy/fonts/source-sans-3-regular.otf", 'O');
        assertRasterized("/assets/academy/fonts/wqy-microhei-modified.ttf", '中');
    }

    private void assertRasterized(String resource, int codePoint) throws Exception {
        byte[] fontBytes;
        try (var input = MsdfGeneratorIntegrationTest.class.getResourceAsStream(
                resource)) {
            assertNotNull(input);
            fontBytes = input.readAllBytes();
        }
        ByteBuffer font = MemoryUtil.memAlloc(fontBytes.length);
        try {
            font.put(fontBytes).flip();
            try (var stack = MemoryStack.stackPush()) {
                var libraryPointer = stack.mallocPointer(1);
                var facePointer = stack.mallocPointer(1);
                assertEquals(FreeType.FT_Err_Ok, FreeType.FT_Init_FreeType(libraryPointer));
                FT_Face face = null;
                try {
                    assertEquals(FreeType.FT_Err_Ok, FreeType.FT_New_Memory_Face(
                            libraryPointer.get(0), font, 0, facePointer));
                    face = FT_Face.create(facePointer.get(0));
                    int glyph = FreeType.FT_Get_Char_Index(face, codePoint);
                    assertTrue(glyph > 0);
                    try (var bitmap = MsdfGenerator.rasterize(face, glyph, codePoint, 32, 4.0F, 128)) {
                        assertNotNull(bitmap);
                        assertTrue(bitmap.getWidth() > 0 && bitmap.getWidth() <= 128);
                        assertTrue(bitmap.getHeight() > 0 && bitmap.getHeight() <= 128);
                        assertTrue(bitmap.getPixels().remaining() >= bitmap.getWidth() * bitmap.getHeight() * 4);
                    }
                } finally {
                    if (face != null) assertEquals(FreeType.FT_Err_Ok, FreeType.FT_Done_Face(face));
                    assertEquals(FreeType.FT_Err_Ok, FreeType.FT_Done_FreeType(libraryPointer.get(0)));
                }
            }
        } finally {
            MemoryUtil.memFree(font);
        }
    }
}
