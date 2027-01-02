package org.academy.nativebridge.msdf;

import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.freetype.FT_BBox;
import org.lwjgl.util.freetype.FT_Face;
import org.lwjgl.util.freetype.FreeType;

import java.nio.ByteBuffer;
import java.util.Objects;

public final class MsdfGenerator {
    static {
        MsdfNativeLibrary.load();
    }

    private MsdfGenerator() {
    }

    public static @Nullable Bitmap rasterize(FT_Face face, int glyphIndex, int codePoint,
                                             int glyphSize, float pxRange, int maxSize) {
        Objects.requireNonNull(face, "face");
        check(FreeType.FT_Load_Glyph(face, glyphIndex, FreeType.FT_LOAD_NO_SCALE) == FreeType.FT_Err_Ok);
        var slot = Objects.requireNonNull(face.glyph(), "glyph slot");
        var outline = slot.outline();
        int pointCount = Short.toUnsignedInt(outline.n_points());
        int contourCount = Short.toUnsignedInt(outline.n_contours());
        if (pointCount == 0 || contourCount == 0) return null;

        require(face.units_per_EM() > 0 && glyphSize > 0 && pxRange > 0 && Float.isFinite(pxRange));
        double scale = (double) glyphSize / face.units_per_EM();
        double range = pxRange / scale;
        Bitmap result;
        try (var stack = MemoryStack.stackPush()) {
            var box = FT_BBox.malloc(stack);
            check(FreeType.FT_Outline_Get_BBox(outline, box) == FreeType.FT_Err_Ok);
            int width = (int) Math.ceil((box.xMax() - box.xMin()) * scale + 2.0 * pxRange);
            int height = (int) Math.ceil((box.yMax() - box.yMin()) * scale + 2.0 * pxRange);
            require(width >= 1 && width <= maxSize && height >= 1 && height <= maxSize,
                    "MSDF glyph exceeds atlas size: " + width + " x " + height);
            double left = box.xMin() - range;
            double bottom = box.yMin() - range;
            var bitmap = new Bitmap(
                    MemoryUtil.memAlloc(Math.multiplyExact(Math.multiplyExact(width, height), 4)),
                    width, height, (int) slot.metrics().horiAdvance(),
                    (float) left, (float) bottom, (float) (left + width / scale),
                    (float) (bottom + height / scale));
            try {
                boolean success = generate(
                        outline.points().address(), pointCount, MemoryUtil.memAddress(outline.tags()),
                        MemoryUtil.memAddress(outline.contours()), contourCount,
                        bitmap.width, bitmap.height, scale, bitmap.left, bitmap.bottom,
                        range, !isCjk(codePoint), bitmap.pixels);
                check(success, "msdfgen failed to generate glyph " + glyphIndex);
                result = bitmap;
            } catch (Throwable failure) {
                bitmap.close();
                throw failure;
            }
        }
        return result;
    }

    private static boolean isCjk(int codePoint) {
        return switch (Character.UnicodeScript.of(codePoint)) {
            case HAN, HIRAGANA, KATAKANA, HANGUL -> true;
            default -> false;
        };
    }

    private static void check(boolean condition) {
        if (!condition) throw new IllegalStateException("FreeType operation failed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }

    private static void require(boolean condition) {
        if (!condition) throw new IllegalArgumentException("Invalid MSDF glyph parameters");
    }

    static native boolean generate(
            long pointsAddress, int pointCount, long tagsAddress, long contoursAddress, int contourCount,
            int width, int height, double scale, double left, double bottom, double range,
            boolean orientContours, ByteBuffer pixels);

    public static final class Bitmap implements AutoCloseable {
        private final ByteBuffer pixels;
        private final int width;
        private final int height;
        private final int advance;
        private final float left;
        private final float bottom;
        private final float right;
        private final float top;

        private Bitmap(ByteBuffer pixels, int width, int height, int advance,
                       float left, float bottom, float right, float top) {
            this.pixels = pixels;
            this.width = width;
            this.height = height;
            this.advance = advance;
            this.left = left;
            this.bottom = bottom;
            this.right = right;
            this.top = top;
        }

        public ByteBuffer getPixels() {
            return pixels;
        }

        public int getWidth() {
            return width;
        }

        public int getHeight() {
            return height;
        }

        public int getAdvance() {
            return advance;
        }

        public float getLeft() {
            return left;
        }

        public float getBottom() {
            return bottom;
        }

        public float getRight() {
            return right;
        }

        public float getTop() {
            return top;
        }

        @Override
        public void close() {
            MemoryUtil.memFree(pixels);
        }
    }
}
