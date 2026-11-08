package org.academy.api.client.render.vfxgraph.render;

import java.nio.ByteBuffer;
import org.academy.api.client.render.vfxgraph.sim.CurveStripBuffer;
import org.joml.Vector3fc;

/** Camera-independent cross-sections. Camera position is used only for origin-relative transport. */
public final class CurveStripMesh {
    public static final int VERTEX_BYTES = 9 * Float.BYTES;
    private CurveStripMesh() {}

    public static int vertexCount(CurveStripBuffer buffer, RenderSpec spec) {
        int count = 0;
        for (int i = 0; i < buffer.count(); i++) {
            var strip = buffer.strip(i);
            if (visible(strip, spec)) count += (strip.size() - 1) * 6 * spec.curveStrip().crossSections();
        }
        return count;
    }

    public static void write(CurveStripBuffer buffer, RenderSpec spec, WorldTransform transform,
                             Vector3fc camera, ByteBuffer out) {
        var scratch = new float[3];
        for (int i = 0; i < buffer.count(); i++) {
            var strip = buffer.strip(i);
            if (!visible(strip, spec)) continue;
            for (int p = 0; p < strip.size() - 1; p++) {
                for (int section = 0; section < spec.curveStrip().crossSections(); section++) {
                    vertex(strip, p, -1, section, spec, transform, camera, scratch, out);
                    vertex(strip, p, 1, section, spec, transform, camera, scratch, out);
                    vertex(strip, p + 1, 1, section, spec, transform, camera, scratch, out);
                    vertex(strip, p + 1, 1, section, spec, transform, camera, scratch, out);
                    vertex(strip, p + 1, -1, section, spec, transform, camera, scratch, out);
                    vertex(strip, p, -1, section, spec, transform, camera, scratch, out);
                }
            }
        }
    }

    private static boolean visible(CurveStripBuffer.Strip strip, RenderSpec spec) {
        var style = spec.curveStrip();
        return spec.matchesArcLayer(strip.layer()) && strip.alpha() * style.alphaScale() * style.alpha() > 0
                && style.widthScale() > 0;
    }

    private static void vertex(CurveStripBuffer.Strip strip, int point, int side, int section, RenderSpec spec,
                               WorldTransform transform, Vector3fc camera, float[] scratch, ByteBuffer out) {
        var style = spec.curveStrip();
        float half = strip.halfWidth(point) * style.widthScale() * side;
        float x = strip.sideX(point), y = strip.sideY(point), z = strip.sideZ(point);
        if (section != 0) {
            // The second surface lies across the first in the supplied frame, never facing the camera.
            x = strip.normalX(point); y = strip.normalY(point); z = strip.normalZ(point);
            float length = (float) Math.sqrt(x * x + y * y + z * z);
            if (Float.isFinite(length) && length > .000001f) { x /= length; y /= length; z /= length; }
            else { x = strip.sideX(point); y = strip.sideY(point); z = strip.sideZ(point); }
        }
        transform.apply(strip.x(point) + x * half, strip.y(point) + y * half, strip.z(point) + z * half, scratch);
        out.putFloat(scratch[0] - camera.x()).putFloat(scratch[1] - camera.y()).putFloat(scratch[2] - camera.z());
        out.putFloat(strip.u(point)).putFloat(side < 0 ? 0 : 1);
        out.putFloat(strip.red() * style.red()).putFloat(strip.green() * style.green()).putFloat(strip.blue() * style.blue());
        out.putFloat(Math.clamp(strip.alpha() * style.alphaScale() * style.alpha(), 0, 1));
    }
}
