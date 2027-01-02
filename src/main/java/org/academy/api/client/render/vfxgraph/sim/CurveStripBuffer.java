package org.academy.api.client.render.vfxgraph.sim;

import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

public final class CurveStripBuffer {
    public static final int MAX_STRIPS = 64;
    public static final int MAX_POINTS = 4096;
    public static final int MAX_POINTS_PER_STRIP = 256;
    private final List<Strip> pool = new ArrayList<>();
    private int count;
    private int points;
    private int pointBudget = MAX_POINTS;

    public void setPointBudget(int maximum) {
        pointBudget = Math.clamp(maximum, 0, MAX_POINTS);
    }

    public void clear() {
        count = 0;
        points = 0;
    }

    public int count() {
        return count;
    }

    public int pointCount() {
        return points;
    }

    public CurveStripBuffer renderSnapshot() {
        var copy = new CurveStripBuffer();
        for (int i = 0; i < count; i++) {
            var source = strip(i);
            var strip = new Strip(source.size);
            strip.reset(source.size, source.layer, source.r, source.g, source.b, source.a);
            strip.closed = source.closed;
            System.arraycopy(source.data, 0, strip.data, 0, strip.data.length);
            copy.pool.add(strip);
        }
        copy.count = count;
        copy.points = points;
        return copy;
    }

    public int remainingPoints() {
        return Math.max(0, pointBudget - points);
    }

    public Strip strip(int index) {
        if (index < 0 || index >= count) throw new IndexOutOfBoundsException(index);
        return pool.get(index);
    }

    public @Nullable Strip add(int requestedPoints, String layer, float r, float g, float b, float a) {
        int size = Math.min(Math.min(requestedPoints, MAX_POINTS_PER_STRIP), pointBudget - points);
        if (count >= MAX_STRIPS || size < 2) return null;
        if (count == pool.size()) pool.add(new Strip());
        else if (pool.get(count).data.length < size * 11) pool.set(count, new Strip());
        var strip = pool.get(count++);
        strip.reset(size, layer, r, g, b, a);
        points += size;
        return strip;
    }

    public float radius(float widthScale) {
        float radius = 0;
        for (int i = 0; i < count; i++) {
            var strip = pool.get(i);
            if (strip.a <= 0) continue;
            for (int p = 0; p < strip.size; p++) {
                radius = Math.max(radius, (float) Math.sqrt((double) strip.x(p) * strip.x(p)
                        + (double) strip.y(p) * strip.y(p) + (double) strip.z(p) * strip.z(p))
                        + strip.halfWidth(p) * widthScale);
            }
        }
        return radius;
    }

    public static final class Strip {
        private final float[] data;
        private final Vector3f previousSide = new Vector3f();
        private final Vector3f sampleSide = new Vector3f();
        private int size;
        private String layer = "";
        private float r, g, b, a;
        private boolean closed;

        public Strip() {
            this(MAX_POINTS_PER_STRIP);
        }

        private Strip(int capacity) {
            data = new float[capacity * 11];
        }

        private void reset(int size, String layer, float r, float g, float b, float a) {
            this.size = size;
            this.layer = layer;
            this.r = r;
            this.g = g;
            this.b = b;
            this.a = a;
            closed = false;
            previousSide.zero();
        }

        public void set(int index, Vector3fc position, Vector3fc tangent, Vector3fc normal, float halfWidth, float u) {
            int at = index * 11;
            data[at] = position.x();
            data[at + 1] = position.y();
            data[at + 2] = position.z();
            var side = sampleSide.set(normal).cross(tangent);
            if (!side.isFinite() || side.lengthSquared() < 0.000001f) {
                side.set(previousSide);
                if (side.lengthSquared() < 0.000001f) {
                    if (Math.abs(tangent.y()) < .9f) side.set(-tangent.z(), 0, tangent.x());
                    else side.set(0, tangent.z(), -tangent.y());
                }
            }
            side.normalize();
            if (index > 0 && side.dot(previousSide) < 0) side.negate();
            previousSide.set(side);
            data[at + 3] = side.x;
            data[at + 4] = side.y;
            data[at + 5] = side.z;
            data[at + 6] = Math.max(0, halfWidth);
            data[at + 7] = u;
            data[at + 8] = normal.x();
            data[at + 9] = normal.y();
            data[at + 10] = normal.z();
        }

        public void finish() {
            int last = (size - 1) * 11;
            float dx = data[last] - data[0], dy = data[last + 1] - data[1], dz = data[last + 2] - data[2];
            closed = size > 2 && dx * dx + dy * dy + dz * dz < .000001f;
            if (closed) {
                System.arraycopy(data, 0, data, last, 7);
                System.arraycopy(data, 8, data, last + 8, 3);
            }
        }

        public int size() {
            return size;
        }

        public boolean closed() {
            return closed;
        }

        public String layer() {
            return layer;
        }

        public float red() {
            return r;
        }

        public float green() {
            return g;
        }

        public float blue() {
            return b;
        }

        public float alpha() {
            return a;
        }

        public float x(int index) {
            return data[index * 11];
        }

        public float y(int index) {
            return data[index * 11 + 1];
        }

        public float z(int index) {
            return data[index * 11 + 2];
        }

        public float sideX(int index) {
            return data[index * 11 + 3];
        }

        public float sideY(int index) {
            return data[index * 11 + 4];
        }

        public float sideZ(int index) {
            return data[index * 11 + 5];
        }

        public float halfWidth(int index) {
            return data[index * 11 + 6];
        }

        public float u(int index) {
            return data[index * 11 + 7];
        }

        public float normalX(int index) {
            return data[index * 11 + 8];
        }

        public float normalY(int index) {
            return data[index * 11 + 9];
        }

        public float normalZ(int index) {
            return data[index * 11 + 10];
        }
    }
}
