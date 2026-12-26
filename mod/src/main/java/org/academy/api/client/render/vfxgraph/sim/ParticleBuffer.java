package org.academy.api.client.render.vfxgraph.sim;

import org.academy.api.client.render.vfxgraph.shape.SurfaceDetailSelector;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;

public final class ParticleBuffer {
    private static final int INITIAL_CAPACITY = 64;

    public static final int TRAIL_LENGTH = 8;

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
    private float[] trailX;
    private float[] trailY;
    private float[] trailZ;
    private int[] trailSize;
    private float[] surfaceNx;
    private float[] surfaceNy;
    private float[] surfaceNz;
    private float[] surfaceClipX;
    private float[] surfaceClipY;
    private float[] surfaceClipZ;
    private float[] surfaceClipW;
    private float[] surfacePenetration;
    private byte[] surfaceDetail;
    private CurveStripBuffer strips = new CurveStripBuffer();
    private int count;

    public ParticleBuffer() {
        this(INITIAL_CAPACITY);
    }

    public ParticleBuffer(int initialCapacity) {
        surfaceNx = new float[initialCapacity];
        surfaceNy = new float[initialCapacity];
        surfaceNz = new float[initialCapacity];
        surfaceClipX = new float[initialCapacity];
        surfaceClipY = new float[initialCapacity];
        surfaceClipZ = new float[initialCapacity];
        surfaceClipW = new float[initialCapacity];
        surfacePenetration = new float[initialCapacity];
        surfaceDetail = new byte[initialCapacity];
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
        trailX = new float[initialCapacity * TRAIL_LENGTH];
        trailY = new float[initialCapacity * TRAIL_LENGTH];
        trailZ = new float[initialCapacity * TRAIL_LENGTH];
        trailSize = new int[initialCapacity];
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
        System.arraycopy(trailX, 0, copy.trailX, 0, count * TRAIL_LENGTH);
        System.arraycopy(trailY, 0, copy.trailY, 0, count * TRAIL_LENGTH);
        System.arraycopy(trailZ, 0, copy.trailZ, 0, count * TRAIL_LENGTH);
        System.arraycopy(trailSize, 0, copy.trailSize, 0, count);
        System.arraycopy(surfaceNx, 0, copy.surfaceNx, 0, count);
        System.arraycopy(surfaceNy, 0, copy.surfaceNy, 0, count);
        System.arraycopy(surfaceNz, 0, copy.surfaceNz, 0, count);
        System.arraycopy(surfaceClipX, 0, copy.surfaceClipX, 0, count);
        System.arraycopy(surfaceClipY, 0, copy.surfaceClipY, 0, count);
        System.arraycopy(surfaceClipZ, 0, copy.surfaceClipZ, 0, count);
        System.arraycopy(surfaceClipW, 0, copy.surfaceClipW, 0, count);
        System.arraycopy(surfacePenetration, 0, copy.surfacePenetration, 0, count);
        System.arraycopy(surfaceDetail, 0, copy.surfaceDetail, 0, count);
        copy.strips = strips.renderSnapshot();
        return copy;
    }

    public int count() {
        return count;
    }

    public int capacity() {
        return px.length;
    }

    public int spawn() {
        if (count == px.length) {
            grow();
        }

        var i = count;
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
        trailSize[i] = 0;
        surfaceNx[i] = 0f;
        surfaceNy[i] = 0f;
        surfaceNz[i] = 1f;
        surfaceClipX[i] = 0f;
        surfaceClipY[i] = 0f;
        surfaceClipZ[i] = 0f;
        surfaceClipW[i] = 1f;
        surfacePenetration[i] = 0f;
        surfaceDetail[i] = 0;
        return count++;
    }

    public void kill(int i) {
        var last = --count;
        if (i != last) {
            surfaceNx[i] = surfaceNx[last];
            surfaceNy[i] = surfaceNy[last];
            surfaceNz[i] = surfaceNz[last];
            surfaceClipX[i] = surfaceClipX[last];
            surfaceClipY[i] = surfaceClipY[last];
            surfaceClipZ[i] = surfaceClipZ[last];
            surfaceClipW[i] = surfaceClipW[last];
            surfacePenetration[i] = surfacePenetration[last];
            surfaceDetail[i] = surfaceDetail[last];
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
            System.arraycopy(trailX, last * TRAIL_LENGTH, trailX, i * TRAIL_LENGTH, TRAIL_LENGTH);
            System.arraycopy(trailY, last * TRAIL_LENGTH, trailY, i * TRAIL_LENGTH, TRAIL_LENGTH);
            System.arraycopy(trailZ, last * TRAIL_LENGTH, trailZ, i * TRAIL_LENGTH, TRAIL_LENGTH);
            trailSize[i] = trailSize[last];
        }
    }

    private void grow() {
        var newCap = px.length * 2;
        surfaceNx = Arrays.copyOf(surfaceNx, newCap);
        surfaceNy = Arrays.copyOf(surfaceNy, newCap);
        surfaceNz = Arrays.copyOf(surfaceNz, newCap);
        surfaceClipX = Arrays.copyOf(surfaceClipX, newCap);
        surfaceClipY = Arrays.copyOf(surfaceClipY, newCap);
        surfaceClipZ = Arrays.copyOf(surfaceClipZ, newCap);
        surfaceClipW = Arrays.copyOf(surfaceClipW, newCap);
        surfacePenetration = Arrays.copyOf(surfacePenetration, newCap);
        surfaceDetail = Arrays.copyOf(surfaceDetail, newCap);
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
        trailX = Arrays.copyOf(trailX, newCap * TRAIL_LENGTH);
        trailY = Arrays.copyOf(trailY, newCap * TRAIL_LENGTH);
        trailZ = Arrays.copyOf(trailZ, newCap * TRAIL_LENGTH);
        trailSize = Arrays.copyOf(trailSize, newCap);
    }

    public void setSurfaceNormal(int i, float x, float y, float z) {
        surfaceNx[i] = x;
        surfaceNy[i] = y;
        surfaceNz[i] = z;
    }

    public float surfaceNormalX(int i) { return surfaceNx[i]; }
    public float surfaceNormalY(int i) { return surfaceNy[i]; }
    public float surfaceNormalZ(int i) { return surfaceNz[i]; }

    public void setSurfaceClipPlane(int i, float x, float y, float z, float w) {
        surfaceClipX[i] = x; surfaceClipY[i] = y; surfaceClipZ[i] = z; surfaceClipW[i] = w;
    }
    public float surfaceClipX(int i) { return surfaceClipX[i]; }
    public float surfaceClipY(int i) { return surfaceClipY[i]; }
    public float surfaceClipZ(int i) { return surfaceClipZ[i]; }
    public float surfaceClipW(int i) { return surfaceClipW[i]; }
    public void setSurfacePenetration(int i, float value) { surfacePenetration[i] = Math.clamp(value, 0, 1); }
    public float surfacePenetration(int i) { return surfacePenetration[i]; }

    public void setSurfaceDetail(int i, int detail) {
        surfaceDetail[i] = (byte) SurfaceDetailSelector.validDetail(detail);
    }
    public int surfaceDetail(int i) { return surfaceDetail[i]; }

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

    public static byte layerByte(String layer) {
        return VfxLayers.id(layer);
    }

    public static byte layerFilter(@Nullable String layer) {
        return layer == null || layer.isEmpty() ? -1 : layerByte(layer);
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
        return trailSize[i];
    }

    public float trailX(int i, int k) {
        return trailX[i * TRAIL_LENGTH + k];
    }

    public float trailY(int i, int k) {
        return trailY[i * TRAIL_LENGTH + k];
    }

    public float trailZ(int i, int k) {
        return trailZ[i * TRAIL_LENGTH + k];
    }

    public void pushTrail(int i, float x, float y, float z) {
        var size = Math.min(trailSize[i], TRAIL_LENGTH - 1);
        var base = i * TRAIL_LENGTH;
        System.arraycopy(trailX, base, trailX, base + 1, size);
        System.arraycopy(trailY, base, trailY, base + 1, size);
        System.arraycopy(trailZ, base, trailZ, base + 1, size);
        trailX[base] = x;
        trailY[base] = y;
        trailZ[base] = z;
        trailSize[i] = size + 1;
    }
}
