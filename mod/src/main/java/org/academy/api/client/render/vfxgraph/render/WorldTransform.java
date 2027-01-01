package org.academy.api.client.render.vfxgraph.render;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

public record WorldTransform(Vector3f position, Quaternionf rotation, float scale, boolean ignoreSceneDepth) {
    private static final WorldTransform IDENTITY = new WorldTransform(new Vector3f(), new Quaternionf(), 1f);

    public WorldTransform(Vector3f position, Quaternionf rotation, float scale) {
        this(position, rotation, scale, false);
    }

    public WorldTransform {
        position = new Vector3f(position);
        rotation = new Quaternionf(rotation);
    }

    public static WorldTransform identity() {
        return IDENTITY;
    }

    public boolean isIdentity() {
        return scale == 1f && position.lengthSquared() == 0f && rotation.equals(IDENTITY.rotation, 0f);
    }

    public void apply(float x, float y, float z, float[] out) {
        var sx = x * scale;
        var sy = y * scale;
        var sz = z * scale;
        var qx = rotation.x;
        var qy = rotation.y;
        var qz = rotation.z;
        var qw = rotation.w;
        var tx = 2f * (qy * sz - qz * sy);
        var ty = 2f * (qz * sx - qx * sz);
        var tz = 2f * (qx * sy - qy * sx);
        out[0] = sx + qw * tx + (qy * tz - qz * ty) + position.x;
        out[1] = sy + qw * ty + (qz * tx - qx * tz) + position.y;
        out[2] = sz + qw * tz + (qx * ty - qy * tx) + position.z;
    }

    public void applyDirection(float x, float y, float z, float[] out) {
        var sx = x * scale;
        var sy = y * scale;
        var sz = z * scale;
        var qx = rotation.x;
        var qy = rotation.y;
        var qz = rotation.z;
        var qw = rotation.w;
        var tx = 2f * (qy * sz - qz * sy);
        var ty = 2f * (qz * sx - qx * sz);
        var tz = 2f * (qx * sy - qy * sx);
        out[0] = sx + qw * tx + (qy * tz - qz * ty);
        out[1] = sy + qw * ty + (qz * tx - qx * tz);
        out[2] = sz + qw * tz + (qx * ty - qy * tx);
    }

    public void applyClipPlane(float x, float y, float z, float offset, Vector3fc camera, float[] out) {
        float localLength = (float) Math.sqrt(x * x + y * y + z * z);
        if (!(localLength > 0.000001f) || Math.abs(scale) < 0.000001f) {
            out[0] = 0;
            out[1] = 0;
            out[2] = 0;
            out[3] = 1;
            return;
        }
        applyDirection(x, y, z, out);
        float worldLength = (float) Math.sqrt(out[0] * out[0] + out[1] * out[1] + out[2] * out[2]);
        out[0] /= worldLength;
        out[1] /= worldLength;
        out[2] /= worldLength;
        out[3] = offset * Math.abs(scale) / localLength
                + out[0] * (camera.x() - position.x) + out[1] * (camera.y() - position.y)
                + out[2] * (camera.z() - position.z);
    }
}
