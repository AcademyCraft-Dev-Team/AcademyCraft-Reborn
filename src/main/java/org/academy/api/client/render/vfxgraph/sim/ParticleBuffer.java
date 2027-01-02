package org.academy.api.client.render.vfxgraph.sim;

import org.academy.api.client.render.vfxgraph.shape.SurfaceDetailSelector;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;

public final class ParticleBuffer {
    public static final int TRAIL_LENGTH = 8;
    private static final int INITIAL_CAPACITY = 64;
    private long nextSeed = 1L;

    private float[] px;
    private float[] seed;
    private byte[] layer;
    private float[] py;
    private float[] pz;
    private float[] vx;
    private float[] vy;
    private float[] vz;
    private float[] cr;
    private float[] cg;
    private float[] cb;
    private float[] alpha;
    private float[] startAlpha;
    private float[] size;
    private float[] startSize;
    private float[] age;
    private float[] lifetime;
    private float[] rotation;
    private float[] mass;
    private @Nullable Trails trails;
    private @Nullable Surfaces surfaces;
    private CurveStripBuffer strips = new CurveStripBuffer();
    private int count;
    private int spawnLimit = Integer.MAX_VALUE;

    public ParticleBuffer() {
        this(INITIAL_CAPACITY);
    }

    public ParticleBuffer(int initialCapacity) {
        px = new float[initialCapacity];
        seed = new float[initialCapacity];
        layer = new byte[initialCapacity];
        py = new float[initialCapacity];
        pz = new float[initialCapacity];
        vx = new float[initialCapacity];
        vy = new float[initialCapacity];
        vz = new float[initialCapacity];
        cr = new float[initialCapacity];
        cg = new float[initialCapacity];
        cb = new float[initialCapacity];
        alpha = new float[initialCapacity];
        startAlpha = new float[initialCapacity];
        size = new float[initialCapacity];
        startSize = new float[initialCapacity];
        age = new float[initialCapacity];
        lifetime = new float[initialCapacity];
        rotation = new float[initialCapacity];
        mass = new float[initialCapacity];
    }

    public static byte layerByte(String layer) {
        return VfxLayers.id(layer);
    }

    public static byte layerFilter(@Nullable String layer) {
        return layer == null || layer.isEmpty() ? -1 : layerByte(layer);
    }

    public ParticleBuffer snapshot() {
        var copy = new ParticleBuffer(Math.max(1, count));
        copy.count = count;
        copy.nextSeed = nextSeed;
        System.arraycopy(px, 0, copy.px, 0, count);
        System.arraycopy(seed, 0, copy.seed, 0, count);
        System.arraycopy(layer, 0, copy.layer, 0, count);
        System.arraycopy(py, 0, copy.py, 0, count);
        System.arraycopy(pz, 0, copy.pz, 0, count);
        System.arraycopy(vx, 0, copy.vx, 0, count);
        System.arraycopy(vy, 0, copy.vy, 0, count);
        System.arraycopy(vz, 0, copy.vz, 0, count);
        System.arraycopy(cr, 0, copy.cr, 0, count);
        System.arraycopy(cg, 0, copy.cg, 0, count);
        System.arraycopy(cb, 0, copy.cb, 0, count);
        System.arraycopy(alpha, 0, copy.alpha, 0, count);
        System.arraycopy(startAlpha, 0, copy.startAlpha, 0, count);
        System.arraycopy(size, 0, copy.size, 0, count);
        System.arraycopy(startSize, 0, copy.startSize, 0, count);
        System.arraycopy(age, 0, copy.age, 0, count);
        System.arraycopy(lifetime, 0, copy.lifetime, 0, count);
        System.arraycopy(rotation, 0, copy.rotation, 0, count);
        System.arraycopy(mass, 0, copy.mass, 0, count);
        if (trails != null) copy.trails = trails.copy(copy.capacity());
        if (surfaces != null) copy.surfaces = surfaces.copy(copy.capacity());
        copy.strips = strips.renderSnapshot();
        return copy;
    }

    public int count() {
        return count;
    }

    public int capacity() {
        return px.length;
    }

    public void setSpawnLimit(int limit) {
        spawnLimit = Math.max(0, limit);
    }

    public int remainingSpawns() {
        return Math.max(0, spawnLimit - count);
    }

    public int spawn() {
        if (count >= spawnLimit) throw new IllegalStateException("Particle budget exhausted");
        if (count == px.length) {
            grow();
        }

        var i = count;
        px[i] = py[i] = pz[i] = 0f;
        vx[i] = vy[i] = vz[i] = 0f;
        cr[i] = cg[i] = cb[i] = 0f;
        lifetime[i] = 0f;
        age[i] = 0f;
        seed[i] = (float) (nextSeed++);
        layer[i] = 0;
        size[i] = 0f;
        startSize[i] = 0f;
        alpha[i] = 0f;
        startAlpha[i] = 0f;
        rotation[i] = 0f;
        mass[i] = 0f;
        if (trails != null) trails.size[i] = 0;
        if (surfaces != null) surfaces.reset(i);
        return count++;
    }

    public void kill(int i) {
        var last = --count;
        if (i != last) {
            if (surfaces != null) surfaces.move(last, i);
            if (trails != null) trails.move(last, i);
            px[i] = px[last];
            seed[i] = seed[last];
            layer[i] = layer[last];
            py[i] = py[last];
            pz[i] = pz[last];
            vx[i] = vx[last];
            vy[i] = vy[last];
            vz[i] = vz[last];
            cr[i] = cr[last];
            cg[i] = cg[last];
            cb[i] = cb[last];
            alpha[i] = alpha[last];
            startAlpha[i] = startAlpha[last];
            size[i] = size[last];
            startSize[i] = startSize[last];
            age[i] = age[last];
            lifetime[i] = lifetime[last];
            rotation[i] = rotation[last];
            mass[i] = mass[last];
        }
    }

    private void grow() {
        var newCap = Math.max(1, px.length * 2);
        if (surfaces != null) surfaces = surfaces.copy(newCap);
        if (trails != null) trails = trails.copy(newCap);
        px = Arrays.copyOf(px, newCap);
        seed = Arrays.copyOf(seed, newCap);
        layer = Arrays.copyOf(layer, newCap);
        py = Arrays.copyOf(py, newCap);
        pz = Arrays.copyOf(pz, newCap);
        vx = Arrays.copyOf(vx, newCap);
        vy = Arrays.copyOf(vy, newCap);
        vz = Arrays.copyOf(vz, newCap);
        cr = Arrays.copyOf(cr, newCap);
        cg = Arrays.copyOf(cg, newCap);
        cb = Arrays.copyOf(cb, newCap);
        alpha = Arrays.copyOf(alpha, newCap);
        startAlpha = Arrays.copyOf(startAlpha, newCap);
        size = Arrays.copyOf(size, newCap);
        startSize = Arrays.copyOf(startSize, newCap);
        age = Arrays.copyOf(age, newCap);
        lifetime = Arrays.copyOf(lifetime, newCap);
        rotation = Arrays.copyOf(rotation, newCap);
        mass = Arrays.copyOf(mass, newCap);
    }

    private Surfaces surfaces() {
        if (surfaces == null) surfaces = new Surfaces(capacity(), count);
        return surfaces;
    }

    public void setSurfaceNormal(int i, float x, float y, float z) {
        var data = surfaces().normal;
        data[3 * i] = x;
        data[3 * i + 1] = y;
        data[3 * i + 2] = z;
    }

    public float surfaceNormalX(int i) {
        return surfaces == null ? 0f : surfaces.normal[3 * i];
    }

    public float surfaceNormalY(int i) {
        return surfaces == null ? 0f : surfaces.normal[3 * i + 1];
    }

    public float surfaceNormalZ(int i) {
        return surfaces == null ? 1f : surfaces.normal[3 * i + 2];
    }

    public void setSurfaceClipPlane(int i, float x, float y, float z, float w) {
        var data = surfaces().clip;
        data[4 * i] = x;
        data[4 * i + 1] = y;
        data[4 * i + 2] = z;
        data[4 * i + 3] = w;
    }

    public float surfaceClipX(int i) {
        return surfaces == null ? 0f : surfaces.clip[4 * i];
    }

    public float surfaceClipY(int i) {
        return surfaces == null ? 0f : surfaces.clip[4 * i + 1];
    }

    public float surfaceClipZ(int i) {
        return surfaces == null ? 0f : surfaces.clip[4 * i + 2];
    }

    public float surfaceClipW(int i) {
        return surfaces == null ? 1f : surfaces.clip[4 * i + 3];
    }

    public void setSurfacePenetration(int i, float value) {
        surfaces().penetration[i] = Math.clamp(value, 0, 1);
    }

    public float surfacePenetration(int i) {
        return surfaces == null ? 0f : surfaces.penetration[i];
    }

    public void setSurfaceDetail(int i, int detail) {
        surfaces().detail[i] = (byte) SurfaceDetailSelector.validDetail(detail);
    }

    public int surfaceDetail(int i) {
        return surfaces == null ? SurfaceDetailSelector.FULL : surfaces.detail[i];
    }

    public CurveStripBuffer strips() {
        return strips;
    }

    public float positionX(int i) {
        return px[i];
    }

    public float positionY(int i) {
        return py[i];
    }

    public float positionZ(int i) {
        return pz[i];
    }

    public void setPosition(int i, float x, float y, float z) {
        px[i] = x;
        py[i] = y;
        pz[i] = z;
    }

    public float seed(int i) {
        return seed[i];
    }

    public byte layer(int i) {
        return layer[i];
    }

    public void setLayer(int i, byte layer) {
        this.layer[i] = layer;
    }

    public float velocityX(int i) {
        return vx[i];
    }

    public float velocityY(int i) {
        return vy[i];
    }

    public float velocityZ(int i) {
        return vz[i];
    }

    public void setVelocity(int i, float x, float y, float z) {
        vx[i] = x;
        vy[i] = y;
        vz[i] = z;
    }

    public float colorR(int i) {
        return cr[i];
    }

    public float colorG(int i) {
        return cg[i];
    }

    public float colorB(int i) {
        return cb[i];
    }

    public float alpha(int i) {
        return alpha[i];
    }

    public float startAlpha(int i) {
        return startAlpha[i];
    }

    public void setColor(int i, float r, float g, float b, float a) {
        cr[i] = r;
        cg[i] = g;
        cb[i] = b;
        alpha[i] = a;
        startAlpha[i] = a;
    }

    public void setColorRgb(int i, float r, float g, float b) {
        cr[i] = r;
        cg[i] = g;
        cb[i] = b;
    }

    public void setAlpha(int i, float a) {
        alpha[i] = a;
    }

    public void scaleAlpha(int i, float multiplier) {
        alpha[i] *= multiplier;
        startAlpha[i] *= multiplier;
    }

    public float size(int i) {
        return size[i];
    }

    public float startSize(int i) {
        return startSize[i];
    }

    public void setSize(int i, float s) {
        size[i] = s;
        startSize[i] = s;
    }

    public void setSizeScaled(int i, float s) {
        size[i] = s;
    }

    public float age(int i) {
        return age[i];
    }

    public void setAge(int i, float a) {
        age[i] = a;
    }

    public float lifetime(int i) {
        return lifetime[i];
    }

    public void setLifetime(int i, float l) {
        lifetime[i] = l;
    }

    public float rotation(int i) {
        return rotation[i];
    }

    public void setRotation(int i, float r) {
        rotation[i] = r;
    }

    public float mass(int i) {
        return mass[i];
    }

    public void setMass(int i, float m) {
        mass[i] = m;
    }

    public int trailSize(int i) {
        return trails == null ? 0 : trails.size[i];
    }

    public float trailX(int i, int k) {
        return trails == null ? 0f : trails.positions[trails.offset(i, k)];
    }

    public float trailY(int i, int k) {
        return trails == null ? 0f : trails.positions[trails.offset(i, k) + 1];
    }

    public float trailZ(int i, int k) {
        return trails == null ? 0f : trails.positions[trails.offset(i, k) + 2];
    }

    public void pushTrail(int i, float x, float y, float z) {
        if (trails == null) trails = new Trails(capacity());
        trails.push(i, x, y, z);
    }

    private record Surfaces(float[] normal, float[] clip, float[] penetration, byte[] detail) {
        Surfaces(int capacity, int count) {
            this(new float[3 * capacity], new float[4 * capacity], new float[capacity], new byte[capacity]);
            for (int i = 0; i < count; i++) {
                normal[3 * i + 2] = 1f;
                clip[4 * i + 3] = 1f;
            }
        }

        Surfaces copy(int capacity) {
            return new Surfaces(Arrays.copyOf(normal, 3 * capacity), Arrays.copyOf(clip, 4 * capacity),
                    Arrays.copyOf(penetration, capacity), Arrays.copyOf(detail, capacity));
        }

        void reset(int i) {
            normal[3 * i] = normal[3 * i + 1] = 0f;
            normal[3 * i + 2] = 1f;
            clip[4 * i] = clip[4 * i + 1] = clip[4 * i + 2] = 0f;
            clip[4 * i + 3] = 1f;
            penetration[i] = 0f;
            detail[i] = SurfaceDetailSelector.FULL;
        }

        void move(int from, int to) {
            System.arraycopy(normal, 3 * from, normal, 3 * to, 3);
            System.arraycopy(clip, 4 * from, clip, 4 * to, 4);
            penetration[to] = penetration[from];
            detail[to] = detail[from];
        }
    }

    private record Trails(float[] positions, byte[] head, byte[] size) {
        private static final int STRIDE = TRAIL_LENGTH * 3;

        Trails(int capacity) {
            this(new float[capacity * STRIDE], new byte[capacity], new byte[capacity]);
        }

        Trails copy(int capacity) {
            return new Trails(Arrays.copyOf(positions, capacity * STRIDE),
                    Arrays.copyOf(head, capacity), Arrays.copyOf(size, capacity));
        }

        int offset(int i, int k) {
            return i * STRIDE + (head[i] + k) % TRAIL_LENGTH * 3;
        }

        void push(int i, float x, float y, float z) {
            head[i] = (byte) (head[i] == 0 ? TRAIL_LENGTH - 1 : head[i] - 1);
            int offset = offset(i, 0);
            positions[offset] = x;
            positions[offset + 1] = y;
            positions[offset + 2] = z;
            if (size[i] < TRAIL_LENGTH) size[i]++;
        }

        void move(int from, int to) {
            size[to] = size[from];
            if (size[to] == 0) return;
            head[to] = head[from];
            System.arraycopy(positions, from * STRIDE, positions, to * STRIDE, STRIDE);
        }
    }
}
