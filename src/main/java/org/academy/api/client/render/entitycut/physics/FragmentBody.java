package org.academy.api.client.render.entitycut.physics;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.client.render.cut.CutMesh;
import org.academy.api.client.render.cut.CutTriangle;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Bounded cosmetic rigid body in blocks, seconds and unit-density volume mass.
 * Terrain contacts use up to 64 surface samples, swept against static boxes each substep.
 * This is a small-fragment approximation, not an entity or a replacement for server physics.
 */
public final class FragmentBody {
    public static final double GRAVITY = 9.81;
    public static final int MAX_COLLISION_BOXES = 256;
    public static final int MAX_COLLISION_POINTS = 64;
    private static final int MAX_TRIANGLES = 16_384;
    private static final double SUBSTEP = 1.0 / 80;
    private static final double SKIN = .002;
    private static final double FRICTION = .7;
    private static final double RESTITUTION = .06;
    private final double mass;
    private final Vec3 centerOfMassLocal;
    private final Vec3 inverseInertia;
    private final List<Vec3> samples;
    private final Vec3 localMinimum;
    private final Vec3 localMaximum;
    private Vec3 position;
    private Vec3 previousPosition;
    private Vec3 linearVelocity;
    private Vec3 angularVelocity = Vec3.ZERO;
    private final Quaternionf orientation = new Quaternionf();
    private final Quaternionf previousOrientation = new Quaternionf();
    private double quietTime;
    private boolean sleeping;
    private boolean budgetLimited;
    private int lastContactCount;

    private FragmentBody(CutMesh mesh, Vec3 origin, Vec3 velocity) {
        if (mesh.isEmpty() || mesh.triangles().size() > MAX_TRIANGLES) {
            throw new IllegalArgumentException("Fragment mesh is empty or exceeds the triangle budget");
        }
        var components = new LinkedHashMap<Integer, List<CutTriangle>>();
        var candidates = new LinkedHashMap<PointKey, Vec3>();
        var bounds = new Bounds();
        for (var triangle : mesh.triangles()) {
            components.computeIfAbsent(triangle.componentId(), ignored -> new ArrayList<>()).add(triangle);
            for (var vertex : triangle.vertices()) {
                bounds.include(vertex.position());
                candidates.putIfAbsent(PointKey.of(vertex.position()), vertex.position());
            }
            var centroid = triangle.a().position().add(triangle.b().position()).add(triangle.c().position()).scale(1.0 / 3);
            candidates.putIfAbsent(PointKey.of(centroid), centroid);
        }
        localMinimum = bounds.minimum();
        localMaximum = bounds.maximum();
        if (localMaximum.subtract(localMinimum).length() > 64) {
            throw new IllegalArgumentException("Fragment dimensions exceed the cosmetic physics budget");
        }
        var properties = new ArrayList<MassProperties>();
        double totalMass = 0;
        var moment = Vec3.ZERO;
        for (var component : components.values()) {
            var property = massProperties(component);
            properties.add(property);
            totalMass += property.mass;
            moment = moment.add(property.center.scale(property.mass));
        }
        mass = totalMass;
        centerOfMassLocal = moment.scale(1 / mass);
        var inertia = Vec3.ZERO;
        for (var property : properties) {
            var size = property.size;
            var offset = property.center.subtract(centerOfMassLocal);
            inertia = inertia.add(new Vec3(
                    property.mass * ((size.y * size.y + size.z * size.z) / 12 + offset.y * offset.y + offset.z * offset.z),
                    property.mass * ((size.x * size.x + size.z * size.z) / 12 + offset.x * offset.x + offset.z * offset.z),
                    property.mass * ((size.x * size.x + size.y * size.y) / 12 + offset.x * offset.x + offset.y * offset.y)));
        }
        inverseInertia = new Vec3(1 / Math.max(inertia.x, mass * .0001),
                1 / Math.max(inertia.y, mass * .0001), 1 / Math.max(inertia.z, mass * .0001));
        samples = selectSamples(new ArrayList<>(candidates.values()), centerOfMassLocal);
        position = origin.add(centerOfMassLocal);
        previousPosition = position;
        linearVelocity = limited(velocity, 32);
    }

    public static FragmentBody create(CutMesh mesh, Vec3 worldOrigin, Vec3 initialVelocityBlocksPerSecond) {
        Objects.requireNonNull(mesh, "mesh");
        requireFinite(worldOrigin);
        requireFinite(initialVelocityBlocksPerSecond);
        return new FragmentBody(mesh, worldOrigin, initialVelocityBlocksPerSecond);
    }

    public double mass() { return mass; }
    public Vec3 centerOfMassLocal() { return centerOfMassLocal; }
    public boolean isSleeping() { return sleeping; }
    public boolean isBudgetLimited() { return budgetLimited; }
    public int lastContactCount() { return lastContactCount; }

    /** Retains the current visible fragment when its terrain query cannot be evaluated safely. */
    public void suspend() {
        previousPosition = position;
        previousOrientation.set(orientation);
        linearVelocity = angularVelocity = Vec3.ZERO;
        sleeping = budgetLimited = true;
    }

    /** Applies a world impulse at a world point, with the corresponding angular impulse. */
    public void addImpulse(Vec3 impulse, Vec3 worldPoint) {
        requireFinite(impulse);
        requireFinite(worldPoint);
        linearVelocity = limited(linearVelocity.add(impulse.scale(1 / mass)), 32);
        angularVelocity = limited(angularVelocity.add(applyInverseInertia(worldPoint.subtract(position).cross(impulse))), 20);
        sleeping = false;
        budgetLimited = false;
        quietTime = 0;
    }

    /** Advances one client tick, normally dt=1/20; larger calls up to 0.1s remain substepped. */
    public void step(double dt, CollisionWorld world) {
        Objects.requireNonNull(world, "world");
        if (!Double.isFinite(dt) || dt <= 0 || dt > .1) throw new IllegalArgumentException("Physics dt must be in (0, .1]");
        previousPosition = position;
        previousOrientation.set(orientation);
        lastContactCount = 0;
        if (sleeping) return;
        int count = (int) Math.ceil(dt / SUBSTEP);
        double step = dt / count;
        boolean contactThisTick = false;
        for (int i = 0; i < count; i++) {
            contactThisTick |= substep(step, world);
            if (budgetLimited) return;
        }
        if (contactThisTick && linearVelocity.lengthSqr() < .08 * .08 && angularVelocity.lengthSqr() < .14 * .14) {
            quietTime += dt;
            if (quietTime >= .65) {
                sleeping = true;
                linearVelocity = Vec3.ZERO;
                angularVelocity = Vec3.ZERO;
            }
        } else quietTime = 0;
    }

    public Snapshot snapshot() {
        return new Snapshot(position, orientation, linearVelocity, angularVelocity, sleeping);
    }

    public Snapshot interpolated(double partialTick) {
        if (!Double.isFinite(partialTick)) throw new IllegalArgumentException("Interpolation must be finite");
        float fraction = (float) Math.clamp(partialTick, 0, 1);
        return new Snapshot(previousPosition.lerp(position, fraction),
                new Quaternionf(previousOrientation).slerp(orientation, fraction), linearVelocity, angularVelocity, sleeping);
    }

    public AABB bounds() {
        return bounds(position, orientation);
    }

    public record Snapshot(Vec3 position, Quaternionf orientation, Vec3 linearVelocity, Vec3 angularVelocity, boolean sleeping) {
        public Snapshot {
            orientation = new Quaternionf(orientation);
        }

        @Override public Quaternionf orientation() { return new Quaternionf(orientation); }
    }

    private boolean substep(double dt, CollisionWorld world) {
        var oldPosition = position;
        var oldOrientation = new Quaternionf(orientation);
        var oldBounds = bounds();
        linearVelocity = linearVelocity.add(0, -GRAVITY * dt, 0).scale(Math.exp(-.03 * dt));
        angularVelocity = angularVelocity.scale(Math.exp(-.18 * dt));
        position = position.add(linearVelocity.scale(dt));
        double speed = angularVelocity.length();
        if (speed > 1.0e-8) {
            double halfAngle = speed * dt * .5;
            double scale = Math.sin(halfAngle) / speed;
            orientation.premul(new Quaternionf((float) (angularVelocity.x * scale), (float) (angularVelocity.y * scale),
                    (float) (angularVelocity.z * scale), (float) Math.cos(halfAngle))).normalize();
        }
        var boxes = Objects.requireNonNull(world.collisionBoxes(oldBounds.minmax(bounds()).inflate(SKIN * 2)), "collision boxes");
        if (boxes.size() > MAX_COLLISION_BOXES) {
            position = oldPosition;
            orientation.set(oldOrientation);
            linearVelocity = angularVelocity = Vec3.ZERO;
            sleeping = budgetLimited = true;
            return false;
        }
        var contacts = new ArrayList<Contact>();
        for (var sample : samples) {
            var offset = sample.subtract(centerOfMassLocal);
            var before = oldPosition.add(rotate(oldOrientation, offset));
            var after = position.add(rotate(orientation, offset));
            Contact closest = null;
            for (var box : boxes) {
                var contact = contact(sample, before, after, box.inflate(SKIN));
                if (contact != null && (closest == null || contact.time < closest.time)) closest = contact;
            }
            if (closest != null) contacts.add(closest);
        }
        lastContactCount += contacts.size();
        for (int iteration = 0; iteration < 6; iteration++) {
            for (var contact : contacts) solveVelocity(contact);
        }
        for (int iteration = 0; iteration < 4; iteration++) {
            Contact deepest = null;
            double depth = .00005;
            for (var contact : contacts) {
                double candidate = -contact.normal.dot(worldPoint(contact.local).subtract(contact.planePoint));
                if (candidate > depth) { deepest = contact; depth = candidate; }
            }
            if (deepest == null) break;
            position = position.add(deepest.normal.scale(Math.min(depth, .5) * .85));
        }
        if (!contacts.isEmpty()) {
            // Residual spin loses energy at rough contacts; it is never replaced with a scripted rotation.
            angularVelocity = angularVelocity.scale(Math.exp(-2.8 * dt));
            linearVelocity = linearVelocity.scale(Math.exp(-.12 * dt));
        }
        return !contacts.isEmpty();
    }

    private void solveVelocity(Contact contact) {
        var r = rotate(orientation, contact.local.subtract(centerOfMassLocal));
        var velocity = linearVelocity.add(angularVelocity.cross(r));
        double closing = velocity.dot(contact.normal);
        if (closing >= 0) return;
        double bounce = closing < -1 ? RESTITUTION : 0;
        double normalImpulse = -(1 + bounce) * closing / denominator(r, contact.normal);
        impulse(contact.normal.scale(normalImpulse), r);
        velocity = linearVelocity.add(angularVelocity.cross(r));
        var tangentVelocity = velocity.subtract(contact.normal.scale(velocity.dot(contact.normal)));
        double tangentSpeed = tangentVelocity.length();
        if (tangentSpeed > 1.0e-8) {
            var tangent = tangentVelocity.scale(1 / tangentSpeed);
            double frictionImpulse = Math.min(tangentSpeed / denominator(r, tangent), FRICTION * normalImpulse);
            impulse(tangent.scale(-frictionImpulse), r);
        }
    }

    private double denominator(Vec3 offset, Vec3 direction) {
        return 1 / mass + direction.dot(applyInverseInertia(offset.cross(direction)).cross(offset));
    }

    private void impulse(Vec3 impulse, Vec3 offset) {
        linearVelocity = linearVelocity.add(impulse.scale(1 / mass));
        angularVelocity = angularVelocity.add(applyInverseInertia(offset.cross(impulse)));
    }

    private Vec3 applyInverseInertia(Vec3 vector) {
        var local = rotateConjugate(orientation, vector);
        return rotate(orientation, new Vec3(local.x * inverseInertia.x, local.y * inverseInertia.y, local.z * inverseInertia.z));
    }

    private Vec3 worldPoint(Vec3 local) {
        return position.add(rotate(orientation, local.subtract(centerOfMassLocal)));
    }

    private AABB bounds(Vec3 center, Quaternionf rotation) {
        var bounds = new Bounds();
        for (int corner = 0; corner < 8; corner++) {
            var point = new Vec3((corner & 1) == 0 ? localMinimum.x : localMaximum.x,
                    (corner & 2) == 0 ? localMinimum.y : localMaximum.y,
                    (corner & 4) == 0 ? localMinimum.z : localMaximum.z);
            bounds.include(center.add(rotate(rotation, point.subtract(centerOfMassLocal))));
        }
        return new AABB(bounds.minimum(), bounds.maximum());
    }

    private static Contact contact(Vec3 local, Vec3 start, Vec3 end, AABB box) {
        if (inside(start, box)) {
            if (!inside(end, box)) return null;
            double[] distances = {end.x - box.minX, box.maxX - end.x, end.y - box.minY,
                    box.maxY - end.y, end.z - box.minZ, box.maxZ - end.z};
            int face = 0;
            for (int i = 1; i < distances.length; i++) if (distances[i] < distances[face]) face = i;
            Vec3 normal = axis(face / 2, (face & 1) == 0 ? -1 : 1);
            return new Contact(local, normal, end.add(normal.scale(distances[face])), 0);
        }
        var delta = end.subtract(start);
        double enter = Double.NEGATIVE_INFINITY, exit = Double.POSITIVE_INFINITY;
        Vec3 normal = Vec3.ZERO;
        for (int axis = 0; axis < 3; axis++) {
            double from = component(start, axis), direction = component(delta, axis);
            double minimum = axis == 0 ? box.minX : axis == 1 ? box.minY : box.minZ;
            double maximum = axis == 0 ? box.maxX : axis == 1 ? box.maxY : box.maxZ;
            if (Math.abs(direction) < 1.0e-12) {
                if (from < minimum || from > maximum) return null;
                continue;
            }
            double first = (minimum - from) / direction, last = (maximum - from) / direction;
            double near = Math.min(first, last), far = Math.max(first, last);
            if (near > enter) { enter = near; normal = axis(axis, direction > 0 ? -1 : 1); }
            exit = Math.min(exit, far);
            if (enter > exit) return null;
        }
        if (enter < -1.0e-8 || enter > 1 || exit < 0 || delta.dot(normal) >= 0) return null;
        return new Contact(local, normal, start.lerp(end, Math.max(0, enter)), Math.max(0, enter));
    }

    private static boolean inside(Vec3 point, AABB box) {
        return point.x > box.minX && point.x < box.maxX && point.y > box.minY && point.y < box.maxY
                && point.z > box.minZ && point.z < box.maxZ;
    }

    private static double component(Vec3 value, int axis) { return axis == 0 ? value.x : axis == 1 ? value.y : value.z; }
    private static Vec3 axis(int axis, int sign) { return new Vec3(axis == 0 ? sign : 0, axis == 1 ? sign : 0, axis == 2 ? sign : 0); }

    private static MassProperties massProperties(List<CutTriangle> triangles) {
        var bounds = new Bounds();
        for (var triangle : triangles) for (var vertex : triangle.vertices()) bounds.include(vertex.position());
        var reference = bounds.minimum().add(bounds.maximum()).scale(.5);
        double volume = 0;
        var moment = Vec3.ZERO;
        for (var triangle : triangles) {
            var a = triangle.a().position().subtract(reference);
            var b = triangle.b().position().subtract(reference);
            var c = triangle.c().position().subtract(reference);
            double tetrahedron = a.dot(b.cross(c)) / 6;
            volume += tetrahedron;
            moment = moment.add(a.add(b).add(c).scale(tetrahedron / 4));
        }
        var size = bounds.maximum().subtract(bounds.minimum());
        double boxVolume = size.x * size.y * size.z;
        var center = reference;
        if (Math.abs(volume) > 1.0e-9 && Math.abs(volume) <= boxVolume * 1.001) {
            center = reference.add(moment.scale(1 / volume));
        } else volume = boxVolume;
        return new MassProperties(Math.max(Math.abs(volume), .0001), center, size);
    }

    private static List<Vec3> selectSamples(List<Vec3> candidates, Vec3 center) {
        if (candidates.size() <= MAX_COLLISION_POINTS) return List.copyOf(candidates);
        var result = new ArrayList<Vec3>(MAX_COLLISION_POINTS);
        var nearest = new double[candidates.size()];
        java.util.Arrays.fill(nearest, Double.POSITIVE_INFINITY);
        int selected = 0;
        for (int i = 1; i < candidates.size(); i++) {
            if (candidates.get(i).distanceToSqr(center) > candidates.get(selected).distanceToSqr(center)) selected = i;
        }
        while (result.size() < MAX_COLLISION_POINTS) {
            var point = candidates.get(selected);
            result.add(point);
            int next = 0;
            for (int i = 0; i < candidates.size(); i++) {
                nearest[i] = Math.min(nearest[i], candidates.get(i).distanceToSqr(point));
                if (nearest[i] > nearest[next]) next = i;
            }
            selected = next;
        }
        return List.copyOf(result);
    }

    private static Vec3 rotate(Quaternionf q, Vec3 v) {
        var vector = new Vec3(q.x(), q.y(), q.z());
        var twiceCross = vector.cross(v).scale(2);
        return v.add(twiceCross.scale(q.w())).add(vector.cross(twiceCross));
    }

    private static Vec3 rotateConjugate(Quaternionf q, Vec3 v) {
        var vector = new Vec3(-q.x(), -q.y(), -q.z());
        var twiceCross = vector.cross(v).scale(2);
        return v.add(twiceCross.scale(q.w())).add(vector.cross(twiceCross));
    }

    private static Vec3 limited(Vec3 value, double maximum) {
        double length = value.length();
        return length > maximum ? value.scale(maximum / length) : value;
    }

    private static void requireFinite(Vec3 value) {
        Objects.requireNonNull(value, "vector");
        if (!Double.isFinite(value.x) || !Double.isFinite(value.y) || !Double.isFinite(value.z)
                || !Double.isFinite(value.lengthSqr())) throw new IllegalArgumentException("Physics vectors must be finite");
    }

    private record Contact(Vec3 local, Vec3 normal, Vec3 planePoint, double time) {}
    private record MassProperties(double mass, Vec3 center, Vec3 size) {}
    private record PointKey(long x, long y, long z) {
        static PointKey of(Vec3 point) { return new PointKey(Math.round(point.x * 1.0e6), Math.round(point.y * 1.0e6), Math.round(point.z * 1.0e6)); }
    }

    private static final class Bounds {
        double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        void include(Vec3 point) {
            minX = Math.min(minX, point.x); minY = Math.min(minY, point.y); minZ = Math.min(minZ, point.z);
            maxX = Math.max(maxX, point.x); maxY = Math.max(maxY, point.y); maxZ = Math.max(maxZ, point.z);
        }
        Vec3 minimum() { return new Vec3(minX, minY, minZ); }
        Vec3 maximum() { return new Vec3(maxX, maxY, maxZ); }
    }
}
