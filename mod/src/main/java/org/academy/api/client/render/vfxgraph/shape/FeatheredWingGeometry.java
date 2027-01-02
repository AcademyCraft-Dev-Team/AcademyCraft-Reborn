package org.academy.api.client.render.vfxgraph.shape;

import org.academy.api.client.render.vfxgraph.curve.CurveEmission;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

public final class FeatheredWingGeometry {
    private static final Vector3fc SHOULDER = new Vector3f(.22f, .18f, 0);
    private static final Vector3fc ELBOW = new Vector3f(1.40f, 1.75f, .12f);
    private static final Vector3fc WRIST = new Vector3f(2.95f, 1.95f, .18f);
    private static final Vector3fc HAND = new Vector3f(3.65f, 1.72f, .28f);

    private FeatheredWingGeometry() {
    }

    public static float flightBlend(float bodyPitchRadians) {
        return Float.isFinite(bodyPitchRadians)
                ? Math.clamp(((float) Math.toDegrees(bodyPitchRadians) - 20) / 52.5f, 0, 1) : 0;
    }

    public static Skeleton skeleton(int side, Pose pose) {
        requireSide(side);
        return new Skeleton(point(SHOULDER, side, pose), point(ELBOW, side, pose),
                point(WRIST, side, pose), point(HAND, side, pose));
    }

    public static Feather feather(int side, Pose pose, Row row, int ordinal, int count) {
        requireSide(side);
        if (ordinal < 0 || ordinal >= count) throw new IllegalArgumentException("Invalid feather ordinal");
        float t = count == 1 ? .5f : ordinal / (float) (count - 1);
        Vector3f root;
        Vector3f tip;
        float halfWidth;
        switch (row) {
            case PRIMARY -> {
                root = new Vector3f(WRIST).lerp(HAND, t * .92f);
                tip = new Vector3f(3.15f + 2.55f * (float) Math.pow(t, .76),
                        -.65f + 2.15f * (float) Math.pow(t, 1.55), .38f + .10f * (float) Math.sin(t * Math.PI));
                halfWidth = .32f + .07f * (float) Math.sin(t * Math.PI);
            }
            case SECONDARY -> {
                root = new Vector3f(ELBOW).lerp(WRIST, t);
                tip = new Vector3f(root.x + .30f + .35f * t, -.15f - .42f * t, .39f + .1f * t);
                halfWidth = .34f;
            }
            case LOWER_COVERT -> {
                root = new Vector3f(ELBOW).lerp(WRIST, t).add(0, -.10f, -.08f);
                tip = new Vector3f(root).add(.35f + .2f * t, -1.1f - .25f * t, .1f);
                halfWidth = .31f;
            }
            case UPPER_COVERT -> {
                if (t < .48f) {
                    root = new Vector3f(SHOULDER).lerp(ELBOW, t / .48f);
                    tip = new Vector3f(root).add(.95f, .55f, .08f);
                    halfWidth = .42f;
                } else {
                    root = new Vector3f(ELBOW).lerp(WRIST, (t - .48f) / .52f);
                    tip = new Vector3f(root).add(.35f, -.78f - .30f * (float) Math.sin(t * Math.PI), .08f);
                    halfWidth = .35f;
                }
                root.z -= .14f;
                tip.z -= .14f;
            }
            default -> throw new IllegalArgumentException("Unknown feather row");
        }
        var control = new Vector3f(root).lerp(tip, .52f).add(.04f, -.08f, .10f);
        return new Feather(point(root, side, pose), point(control, side, pose), point(tip, side, pose),
                halfWidth * (.4f + .6f * pose.deploy()));
    }

    public static void emit(CurveEmission out, Pose pose, int primaries, int secondaries, int coverts,
                            int points, Matrix4fc transform, float widthScale) {
        if (primaries < 1 || secondaries < 1 || coverts < 1 || (long) primaries + secondaries + coverts * 2L > 32
                || points < 2 || points > 64) throw new IllegalArgumentException("Invalid wing sampling budget");
        var localPoints = new Vector3f[points];
        for (int s = 0; s < points; s++) localPoints[s] = new Vector3f();
        var point = new Vector3f();
        var tangent = new Vector3f();
        var normal = new Vector3f();
        var wingNormal = new Vector3f();
        float wrap = pose.guard() * .95f;
        float sinWrap = (float) Math.sin(wrap);
        float cosWrap = (float) Math.cos(wrap);
        for (var row : Row.values()) {
            int count = switch (row) {
                case PRIMARY -> primaries;
                case SECONDARY -> secondaries;
                default -> coverts;
            };
            for (int side : new int[]{-1, 1}) {
                wingNormal.set(-side * sinWrap, 0, cosWrap).normalize();
                for (int i = 0; i < count; i++) {
                    var feather = feather(side, pose, row, i, count);
                    var path = out.add();
                    if (path == null) return;
                    for (int sample = 0; sample < points; sample++) {
                        float t = sample / (float) (points - 1), inverse = 1 - t;
                        localPoints[sample].set(feather.root()).mul(inverse * inverse)
                                .fma(2 * inverse * t, feather.control()).fma(t * t, feather.tip());
                    }
                    for (int sample = 0; sample < points; sample++) {
                        int before = Math.max(0, sample - 1);
                        int after = Math.min(points - 1, sample + 1);
                        tangent.set(localPoints[after]).sub(localPoints[before]);
                        if (tangent.lengthSquared() < 1.0e-6f) tangent.set(0, 0, 1);
                        tangent.normalize();
                        float dot = wingNormal.dot(tangent);
                        normal.set(wingNormal).fma(-dot, tangent);
                        if (normal.lengthSquared() < 1.0e-4f) {
                            normal.set(tangent).cross(0, 1, 0);
                            if (normal.lengthSquared() < 1.0e-6f) normal.set(tangent).cross(1, 0, 0);
                        }
                        normal.normalize();
                        transform.transformDirection(normal);
                        if (normal.lengthSquared() > 1.0e-6f) normal.normalize();
                        else normal.set(0, 0, 1);
                        point.set(localPoints[sample]);
                        transform.transformPosition(point);
                        path.addPoint(point.x, point.y, point.z, feather.halfWidth() * widthScale, 0,
                                normal.x, normal.y, normal.z);
                    }
                }
            }
        }
    }

    private static Vector3f point(Vector3fc rest, int side, Pose pose) {
        float opening = .12f + .88f * pose.deploy();
        float distance = (rest.x() - SHOULDER.x()) * opening;
        float wrap = pose.guard() * .95f;
        float x = SHOULDER.x() + distance * (float) Math.cos(wrap) * (1 - .45f * pose.dash() - .2f * pose.guard());

        float sweepY = .08f - 1.13f * pose.flightBlend();
        float sweepZ = 1.05f - .93f * pose.flightBlend();
        float y = rest.y() * pose.deploy() - (1 - pose.deploy()) * distance * .50f
                + distance * pose.flap() + pose.dash() * distance * sweepY;
        float z = rest.z() + distance * (sweepZ * pose.dash() - .65f * (float) Math.sin(wrap))
                + (1 - pose.deploy()) * distance * .45f;
        return new Vector3f(side * x, y, z);
    }

    private static void requireSide(int side) {
        if (side != -1 && side != 1) throw new IllegalArgumentException("Wing side must be -1 or 1");
    }

    public enum Row {PRIMARY, SECONDARY, LOWER_COVERT, UPPER_COVERT}

    public record Pose(float deploy, float flap, float guard, float dash, float flightBlend) {
        public Pose {
            if (!Float.isFinite(deploy + flap + guard + dash + flightBlend))
                throw new IllegalArgumentException("Non-finite wing pose");
            deploy = Math.clamp(deploy, 0, 1);
            flap = Math.clamp(flap, -.5f, .5f);
            guard = Math.clamp(guard, 0, 1);
            dash = Math.clamp(dash, 0, 1);
            flightBlend = Math.clamp(flightBlend, 0, 1);
        }

        public Pose(float deploy, float flap, float guard, float dash) {
            this(deploy, flap, guard, dash, 0);
        }
    }

    public record Skeleton(Vector3f shoulder, Vector3f elbow, Vector3f wrist, Vector3f hand) {
    }

    public record Feather(Vector3f root, Vector3f control, Vector3f tip, float halfWidth) {
    }
}
