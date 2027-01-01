package org.academy.api.client.render.vfxgraph.curve;

import org.lwjgl.BufferUtils;

import java.nio.ByteBuffer;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tube extrusion with stable disconnected runs and caller-owned streaming buffers.
 */
public final class CurveToMeshBuilder {
    public static final int FLOATS_PER_VERTEX = 12;
    public static final int VERTEX_STRIDE = FLOATS_PER_VERTEX * 4;
    private static final ConcurrentHashMap<Integer, Profile> PROFILES = new ConcurrentHashMap<>();
    private static final PositionNormalWriter LOCAL = (out, at, x, y, z, nx, ny, nz) ->
            out.putFloat(at, x).putFloat(at + 4, y).putFloat(at + 8, z)
                    .putFloat(at + 12, nx).putFloat(at + 16, ny).putFloat(at + 20, nz);
    private CurveToMeshBuilder() {
    }

    private static int resolution(TubeCurve arc, int requested) {
        if (arc.maxTubeSegments() > 0) requested = Math.min(requested, arc.maxTubeSegments());
        return Math.clamp(requested, 3, 64);
    }

    /**
     * Counts only runs containing at least two points; holes must never be bridged by an index.
     */
    public static Size measure(TubeCurve arc, int requested) {
        int rings = resolution(arc, requested), vertices = 0, indices = 0, from = 0;
        for (var to = 1; to <= arc.size(); to++) {
            if (to < arc.size() && arc.segment(to) == arc.segment(to - 1)) continue;
            var length = to - from;
            if (length >= 2) {
                vertices += length * rings;
                indices += (length - 1) * rings * 6;
                if (arc.endCap()) {
                    vertices += rings + 1;
                    indices += rings * 3;
                }
            }
            from = to;
        }
        return new Size(vertices, indices);
    }

    /**
     * Append without allocating per curve/ring. Buffers remain in write mode. Returns appended vertices.
     */
    public static int append(TubeCurve arc, int requested, float r, float g, float b, float a,
                             float brightnessScale, ByteBuffer vertices, ByteBuffer indices, int baseVertex) {
        return append(arc, requested, r, g, b, a, brightnessScale, vertices, indices, baseVertex, LOCAL);
    }

    public static int append(TubeCurve arc, int requested, float r, float g, float b, float a,
                             float brightnessScale, ByteBuffer vertices, ByteBuffer indices, int baseVertex,
                             PositionNormalWriter writer) {
        var rings = resolution(arc, requested);
        var profile = PROFILES.computeIfAbsent(rings, count -> {
            var cos = new float[count];
            var sin = new float[count];
            var u = new float[count];
            for (var i = 0; i < count; i++) {
                var angle = (float) (i * Math.PI * 2.0 / count);
                cos[i] = (float) Math.cos(angle);
                sin[i] = (float) Math.sin(angle);
                u[i] = (float) i / count;
            }
            return new Profile(cos, sin, u);
        });
        int from = 0, vertexOffset = baseVertex;
        for (var to = 1; to <= arc.size(); to++) {
            if (to < arc.size() && arc.segment(to) == arc.segment(to - 1)) continue;
            var length = to - from;
            if (length < 2) {
                from = to;
                continue;
            }
            float rx = 0, ry = 0, rz = 0;
            for (var i = from; i < to; i++) {
                int previous = Math.max(from, i - 1), next = Math.min(to - 1, i + 1);
                float tx = arc.x(next) - arc.x(previous), ty = arc.y(next) - arc.y(previous), tz = arc.z(next) - arc.z(previous);
                var magnitude = (float) Math.sqrt(tx * tx + ty * ty + tz * tz);
                if (magnitude < 1e-6f) {
                    tx = 0;
                    ty = 1;
                    tz = 0;
                } else {
                    tx /= magnitude;
                    ty /= magnitude;
                    tz /= magnitude;
                }
                if (i > from) {
                    var dot = rx * tx + ry * ty + rz * tz;
                    rx -= dot * tx;
                    ry -= dot * ty;
                    rz -= dot * tz;
                }
                magnitude = (float) Math.sqrt(rx * rx + ry * ry + rz * rz);
                if (i == from || magnitude < 1e-6f) {
                    if (Math.abs(ty) < 0.9f) {
                        rx = -tz;
                        ry = 0;
                        rz = tx;
                    } else {
                        rx = 0;
                        ry = tz;
                        rz = -ty;
                    }
                    magnitude = (float) Math.sqrt(rx * rx + ry * ry + rz * rz);
                }
                if (magnitude < 1e-6f) {
                    rx = 1;
                    ry = 0;
                    rz = 0;
                } else {
                    rx /= magnitude;
                    ry /= magnitude;
                    rz /= magnitude;
                }
                float ux = ty * rz - tz * ry, uy = tz * rx - tx * rz, uz = tx * ry - ty * rx;
                float radius = arc.width(i), v = (float) (i - from) / (length - 1);
                var brightness = brightnessScale == 1f ? 1f : (float) Math.pow(brightnessScale, arc.generation(i));
                float x = arc.x(i), y = arc.y(i), z = arc.z(i);
                float red = r * brightness, green = g * brightness, blue = b * brightness;
                for (var j = 0; j < rings; j++) {
                    var nx = rx * profile.cos[j] + ux * profile.sin[j];
                    var ny = ry * profile.cos[j] + uy * profile.sin[j];
                    var nz = rz * profile.cos[j] + uz * profile.sin[j];
                    vertex(vertices, writer, x + nx * radius, y + ny * radius, z + nz * radius, nx, ny, nz,
                            profile.u[j], v, red, green, blue, a);
                }
                if (arc.endCap() && i == to - 1) {
                    // Separate rim vertices preserve the hard normal between the tube and its flat end.
                    for (var j = 0; j <= rings; j++) {
                        var cx = j == rings ? 0 : profile.cos[j];
                        var cy = j == rings ? 0 : profile.sin[j];
                        vertex(vertices, writer, x + (rx * cx + ux * cy) * radius, y + (ry * cx + uy * cy) * radius,
                                z + (rz * cx + uz * cy) * radius, tx, ty, tz,
                                .5f + cx * .5f, .5f + cy * .5f, red, green, blue, a);
                    }
                }
            }
            for (var i = from; i < to - 1; i++) {
                int ring0 = vertexOffset + (i - from) * rings, ring1 = ring0 + rings;
                for (var j = 0; j < rings; j++) {
                    var j1 = j + 1 == rings ? 0 : j + 1;
                    var at = indices.position();
                    indices.putInt(at, ring0 + j).putInt(at + 4, ring1 + j).putInt(at + 8, ring0 + j1);
                    indices.putInt(at + 12, ring0 + j1).putInt(at + 16, ring1 + j).putInt(at + 20, ring1 + j1);
                    indices.position(at + 6 * Integer.BYTES);
                }
            }
            vertexOffset += length * rings;
            if (arc.endCap()) {
                var center = vertexOffset + rings;
                for (var j = 0; j < rings; j++) {
                    indices.putInt(center).putInt(vertexOffset + j).putInt(vertexOffset + (j + 1 == rings ? 0 : j + 1));
                }
                vertexOffset += rings + 1;
            }
            from = to;
        }
        return vertexOffset - baseVertex;
    }

    private static void vertex(ByteBuffer out, PositionNormalWriter writer,
                               float x, float y, float z, float nx, float ny, float nz, float u, float v,
                               float r, float g, float b, float a) {
        int at = out.position();
        writer.write(out, at, x, y, z, nx, ny, nz);
        out.putFloat(at + 24, u).putFloat(at + 28, v);
        out.putFloat(at + 32, r).putFloat(at + 36, g).putFloat(at + 40, b).putFloat(at + 44, a);
        out.position(at + VERTEX_STRIDE);
    }

    /**
     * Compatibility/export convenience. Runtime rendering uses append with reusable buffers.
     */
    public static MeshData build(TubeCurve arc, int segmentRes, float r, float g, float b, float a, float brightnessScale) {
        var size = measure(arc, segmentRes);
        if (size.vertices == 0) return MeshData.EMPTY;
        var vertices = BufferUtils.createByteBuffer(size.vertices * VERTEX_STRIDE);
        var indexBytes = ByteBuffer.allocate(size.indices * 4);
        append(arc, segmentRes, r, g, b, a, brightnessScale, vertices, indexBytes, 0);
        var indices = new int[size.indices];
        indexBytes.flip();
        indexBytes.asIntBuffer().get(indices);
        vertices.flip();
        return new MeshData(vertices, indices, size.vertices, size.indices);
    }

    @FunctionalInterface
    public interface PositionNormalWriter {
        void write(ByteBuffer out, int at, float x, float y, float z, float nx, float ny, float nz);
    }

    private record Profile(float[] cos, float[] sin, float[] u) {
    }

    public record Size(int vertices, int indices) {
    }

    public record MeshData(ByteBuffer vertexBuffer, int[] indices, int vertexCount, int indexCount) {
        public static final MeshData EMPTY = new MeshData(BufferUtils.createByteBuffer(0), new int[0], 0, 0);

        public int vertexBytes() {
            return vertexCount * VERTEX_STRIDE;
        }
    }
}
