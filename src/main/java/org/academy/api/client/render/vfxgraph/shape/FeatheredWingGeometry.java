package org.academy.api.client.render.vfxgraph.shape;

import java.util.ArrayList;
import java.util.List;
import org.academy.api.common.arc.ArcPath;
import org.academy.api.common.arc.modifier.TaperModifier;
import org.academy.api.common.arc.path.PolylinePath;
import org.academy.api.common.arc.property.AttributeCurve;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/** Entity-neutral articulated feather wings, sampled in a shoulder attachment's local frame. */
public final class FeatheredWingGeometry {
    private static final Vector3fc SHOULDER = new Vector3f(.22f, .18f, 0);
    private static final Vector3fc ELBOW = new Vector3f(1.40f, 1.75f, .12f);
    private static final Vector3fc WRIST = new Vector3f(2.95f, 1.95f, .18f);
    private static final Vector3fc HAND = new Vector3f(3.65f, 1.72f, .28f);

    private FeatheredWingGeometry() {}

    public enum Row { PRIMARY, SECONDARY, LOWER_COVERT, UPPER_COVERT }
    public record Pose(float deploy, float flap, float guard, float dash, float flightBlend) {
        public Pose {
            if (!Float.isFinite(deploy + flap + guard + dash + flightBlend)) throw new IllegalArgumentException("Non-finite wing pose");
            deploy = Math.clamp(deploy, 0, 1);
            flap = Math.clamp(flap, -.5f, .5f);
            guard = Math.clamp(guard, 0, 1);
            dash = Math.clamp(dash, 0, 1);
            flightBlend = Math.clamp(flightBlend, 0, 1);
        }
        public Pose(float deploy, float flap, float guard, float dash) { this(deploy, flap, guard, dash, 0); }
    }
    public record Skeleton(Vector3f shoulder, Vector3f elbow, Vector3f wrist, Vector3f hand) {}
    public record Feather(Vector3f root, Vector3f control, Vector3f tip, float halfWidth) {}

    /** Body-local folding follows the torso's rendered transition from hover to forward flight. */
    public static float flightBlend(float bodyPitchRadians) {
        return Float.isFinite(bodyPitchRadians)
                ? Math.clamp(((float) Math.toDegrees(bodyPitchRadians) - 20) / 52.5f, 0, 1) : 0;
    }

    public static Skeleton skeleton(int side, Pose pose) {
        requireSide(side);
        return new Skeleton(point(SHOULDER, side, pose), point(ELBOW, side, pose),
                point(WRIST, side, pose), point(HAND, side, pose));
    }

    /** Primary and secondary vanes overlap, while two shorter rows cover their exposed roots. */
    public static Feather feather(int side, Pose pose, Row row, int ordinal, int count) {
        requireSide(side);
        if (count < 1 || ordinal < 0 || ordinal >= count) throw new IllegalArgumentException("Invalid feather ordinal");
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

    /** Current-frame paths with physical half-width in THICKNESS. A strip width of two preserves it. */
    public static List<ArcPath> paths(Pose pose, int primaries, int secondaries, int coverts, int points) {
        if (primaries < 1 || secondaries < 1 || coverts < 1 || (long) primaries + secondaries + coverts * 2L > 32
                || points < 2 || points > 64) throw new IllegalArgumentException("Invalid wing sampling budget");
        var paths = new ArrayList<ArcPath>();
        for (var row : Row.values()) {
            int count = switch (row) { case PRIMARY -> primaries; case SECONDARY -> secondaries; default -> coverts; };
            for (int side : new int[]{-1, 1}) for (int i = 0; i < count; i++) {
                var feather = feather(side, pose, row, i, count);
                var vertices = new ArrayList<Vector3fc>(points);
                for (int sample = 0; sample < points; sample++) {
                    float t = sample / (float) (points - 1), inverse = 1 - t;
                    vertices.add(new Vector3f(feather.root()).mul(inverse * inverse)
                            .fma(2 * inverse * t, feather.control()).fma(t * t, feather.tip()));
                }
                paths.add(new ArcPath(new PolylinePath(vertices),
                        List.of(new TaperModifier(new AttributeCurve(List.of()), feather.halfWidth())), 1, List.of()));
            }
        }
        return paths;
    }

    private static Vector3f point(Vector3fc rest, int side, Pose pose) {
        float opening = .12f + .88f * pose.deploy();
        float distance = (rest.x() - SHOULDER.x()) * opening;
        float wrap = pose.guard() * .95f;
        float x = SHOULDER.x() + distance * (float) Math.cos(wrap) * (1 - .45f * pose.dash() - .2f * pose.guard());
        // A forward-leaning body turns local +Z into its upward back normal. Fold toward the
        // feet/local -Y in flight so the wings trail the actor instead of standing above it.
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
}
