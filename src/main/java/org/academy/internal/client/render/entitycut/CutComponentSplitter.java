package org.academy.internal.client.render.entitycut;

import net.minecraft.world.phys.Vec3;
import org.academy.api.client.render.cut.CutTriangle;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntSupplier;

/**
 * Purely geometric component partitioner for captured batches that did not emit explicit
 * cube boundaries (for example third-party model libraries without dedicated mixins).
 *
 * <p>Triangles are grouped incrementally along opposite half-edges. As soon as an active
 * group closes all of its half-edges into a watertight oriented 2-manifold shell, it is
 * sealed immediately so touching or coplanar cubes submitted afterwards remain separate
 * components and keep deterministic cross-frame IDs.</p>
 */
final class CutComponentSplitter {
    private static final double VERTEX_EPSILON = 1.0e-5;
    private static final double VERTEX_EPSILON_SQ = VERTEX_EPSILON * VERTEX_EPSILON;
    private static final double CELL_SIZE = 1.0e-4;
    private static final double VOLUME_EPSILON6 = 6.0e-9;

    private CutComponentSplitter() {
    }

    static void assignComponents(List<CutTriangle> output, int batchStart, int initialComponent, IntSupplier components) {
        int count = output.size() - batchStart;
        if (count <= 1) return;

        var vertices = new VertexPool();
        var activeByOpenEdge = new HashMap<Long, Deque<Group>>();
        var allGroups = new ArrayList<Group>();

        for (int local = 0; local < count; local++) {
            var tri = output.get(batchStart + local);
            int a = vertices.index(tri.a().position());
            int b = vertices.index(tri.b().position());
            int c = vertices.index(tri.c().position());
            if (a < 0 || b < 0 || c < 0 || a == b || b == c || c == a) {
                var degenerate = new Group(local);
                degenerate.triangles.add(local);
                degenerate.sealed = true;
                allGroups.add(degenerate);
                continue;
            }

            long e0 = directedEdge(a, b);
            long e1 = directedEdge(b, c);
            long e2 = directedEdge(c, a);
            long r0 = directedEdge(b, a);
            long r1 = directedEdge(c, b);
            long r2 = directedEdge(a, c);
            long u0 = undirectedEdge(a, b);
            long u1 = undirectedEdge(b, c);
            long u2 = undirectedEdge(c, a);

            var candidates = new LinkedHashSet<Group>(3);
            collectCompatible(activeByOpenEdge, r0, a, b, c, e0, e1, e2, u0, u1, u2, vertices, candidates);
            collectCompatible(activeByOpenEdge, r1, a, b, c, e0, e1, e2, u0, u1, u2, vertices, candidates);
            collectCompatible(activeByOpenEdge, r2, a, b, c, e0, e1, e2, u0, u1, u2, vertices, candidates);

            Group target;
            if (candidates.isEmpty()) {
                target = new Group(local);
                allGroups.add(target);
            } else if (candidates.size() == 1) {
                target = candidates.getFirst();
            } else {
                var ordered = new ArrayList<>(candidates);
                ordered.sort(Comparator
                        .<Group>comparingInt(g -> matchCount(g, r0, r1, r2))
                        .thenComparingInt(g -> g.lastIndex)
                        .reversed());
                target = ordered.getFirst();
                for (int i = 1; i < ordered.size(); i++) {
                    var other = ordered.get(i);
                    if (!other.absorbed && canMerge(target, other) && canAcceptAfterMerge(target, other, e0, e1, e2, u0, u1, u2)) {
                        merge(target, other, activeByOpenEdge);
                    }
                }
            }

            addTriangle(target, local, a, b, c, e0, e1, e2, r0, r1, r2, u0, u1, u2, vertices, activeByOpenEdge);
            if (target.openHalfEdges.isEmpty() && target.triangles.size() >= 4
                    && Math.abs(target.signedVolume6) > VOLUME_EPSILON6) {
                target.sealed = true;
            }
        }

        var liveGroups = new ArrayList<Group>();
        for (var group : allGroups) {
            if (!group.absorbed && !group.triangles.isEmpty()) liveGroups.add(group);
        }
        if (liveGroups.size() <= 1) return;

        liveGroups.sort(Comparator.comparingInt(g -> g.firstIndex));
        for (int groupIndex = 0; groupIndex < liveGroups.size(); groupIndex++) {
            int componentId = groupIndex == 0 ? initialComponent : components.getAsInt();
            var group = liveGroups.get(groupIndex);
            for (int local : group.triangles) {
                int index = batchStart + local;
                var tri = output.get(index);
                if (tri.componentId() != componentId) {
                    output.set(index, new CutTriangle(tri.materialId(), componentId, tri.a(), tri.b(), tri.c()));
                }
            }
        }
    }

    private static void collectCompatible(Map<Long, Deque<Group>> index, long reverseEdge,
                                          int a, int b, int c,
                                          long e0, long e1, long e2, long u0, long u1, long u2,
                                          VertexPool vertices, Set<Group> out) {
        var deque = index.get(reverseEdge);
        if (deque == null || deque.isEmpty()) return;
        var incomingNormal = triangleNormal(vertices.position(a), vertices.position(b), vertices.position(c));
        for (var group : deque) {
            if (group.absorbed || group.sealed) continue;
            if (canAccept(group, e0, e1, e2, u0, u1, u2)
                    && !isOpposingCoplanarSheet(group, reverseEdge, incomingNormal)) {
                out.add(group);
                return;
            }
        }
    }

    private static boolean isOpposingCoplanarSheet(Group group, long reverseEdge, Vec3 incomingNormal) {
        if (incomingNormal == null) return false;
        var existingNormal = group.openEdgeNormals.get(reverseEdge);
        return existingNormal != null && existingNormal.dot(incomingNormal) < -0.999;
    }

    private static boolean canAccept(Group group, long e0, long e1, long e2, long u0, long u1, long u2) {
        return !group.closedEdges.contains(u0) && !group.closedEdges.contains(u1) && !group.closedEdges.contains(u2)
                && !group.openHalfEdges.contains(e0) && !group.openHalfEdges.contains(e1) && !group.openHalfEdges.contains(e2);
    }

    private static boolean canMerge(Group primary, Group secondary) {
        var smallerClosed = primary.closedEdges.size() <= secondary.closedEdges.size()
                ? primary.closedEdges : secondary.closedEdges;
        var largerClosed = smallerClosed == primary.closedEdges ? secondary.closedEdges : primary.closedEdges;
        for (long edge : smallerClosed) {
            if (largerClosed.contains(edge)) return false;
        }
        for (long edge : secondary.openHalfEdges) {
            if (primary.openHalfEdges.contains(edge)) return false;
            if (primary.closedEdges.contains(undirectedFromDirected(edge))) return false;
        }
        for (long edge : primary.openHalfEdges) {
            if (secondary.closedEdges.contains(undirectedFromDirected(edge))) return false;
        }
        return true;
    }

    private static boolean canAcceptAfterMerge(Group primary, Group secondary,
                                               long e0, long e1, long e2, long u0, long u1, long u2) {
        if (!canAccept(primary, e0, e1, e2, u0, u1, u2) || !canAccept(secondary, e0, e1, e2, u0, u1, u2)) {
            return false;
        }
        // Reject if merging two groups closes an edge that the incoming triangle also touches.
        return wouldLeaveEdgeOpen(primary, secondary, e0, u0)
                && wouldLeaveEdgeOpen(primary, secondary, e1, u1)
                && wouldLeaveEdgeOpen(primary, secondary, e2, u2);
    }

    private static boolean wouldLeaveEdgeOpen(Group primary, Group secondary, long directed, long undirected) {
        long reverse = reverseDirected(directed);
        return !((primary.openHalfEdges.contains(directed) && secondary.openHalfEdges.contains(reverse))
                || (primary.openHalfEdges.contains(reverse) && secondary.openHalfEdges.contains(directed))
                || primary.closedEdges.contains(undirected)
                || secondary.closedEdges.contains(undirected));
    }

    private static void merge(Group primary, Group secondary, Map<Long, Deque<Group>> index) {
        primary.firstIndex = Math.min(primary.firstIndex, secondary.firstIndex);
        primary.lastIndex = Math.max(primary.lastIndex, secondary.lastIndex);
        primary.triangles.addAll(secondary.triangles);
        primary.closedEdges.addAll(secondary.closedEdges);
        primary.signedVolume6 += secondary.signedVolume6;
        for (long edge : secondary.openHalfEdges) {
            removeOpenEdge(index, edge, secondary);
            var normal = secondary.openEdgeNormals.get(edge);
            long reverse = reverseDirected(edge);
            if (primary.openHalfEdges.remove(reverse)) {
                primary.openEdgeNormals.remove(reverse);
                removeOpenEdge(index, reverse, primary);
                primary.closedEdges.add(undirectedFromDirected(edge));
            } else {
                primary.openHalfEdges.add(edge);
                if (normal != null) primary.openEdgeNormals.put(edge, normal);
                addOpenEdge(index, edge, primary);
            }
        }
        secondary.openHalfEdges.clear();
        secondary.openEdgeNormals.clear();
        secondary.closedEdges.clear();
        secondary.triangles.clear();
        secondary.absorbed = true;
    }

    private static void addTriangle(Group group, int local,
                                    int a, int b, int c,
                                    long e0, long e1, long e2,
                                    long r0, long r1, long r2,
                                    long u0, long u1, long u2,
                                    VertexPool vertices,
                                    Map<Long, Deque<Group>> index) {
        group.triangles.add(local);
        group.lastIndex = local;
        var pa = vertices.position(a);
        var pb = vertices.position(b);
        var pc = vertices.position(c);
        group.signedVolume6 += pa.dot(pb.cross(pc));
        var normal = triangleNormal(pa, pb, pc);
        applyEdge(group, e0, r0, u0, normal, index);
        applyEdge(group, e1, r1, u1, normal, index);
        applyEdge(group, e2, r2, u2, normal, index);
    }

    private static void applyEdge(Group group, long directed, long reverse, long undirected,
                                  Vec3 normal, Map<Long, Deque<Group>> index) {
        if (group.openHalfEdges.remove(reverse)) {
            group.openEdgeNormals.remove(reverse);
            removeOpenEdge(index, reverse, group);
            group.closedEdges.add(undirected);
        } else {
            group.openHalfEdges.add(directed);
            if (normal != null) group.openEdgeNormals.put(directed, normal);
            addOpenEdge(index, directed, group);
        }
    }

    private static Vec3 triangleNormal(Vec3 a, Vec3 b, Vec3 c) {
        var cross = b.subtract(a).cross(c.subtract(a));
        double lenSq = cross.lengthSqr();
        return lenSq > 1.0e-18 ? cross.scale(1.0 / Math.sqrt(lenSq)) : null;
    }

    private static void addOpenEdge(Map<Long, Deque<Group>> index, long edge, Group group) {
        index.computeIfAbsent(edge, ignored -> new ArrayDeque<>(2)).addFirst(group);
    }

    private static void removeOpenEdge(Map<Long, Deque<Group>> index, long edge, Group group) {
        var deque = index.get(edge);
        if (deque == null) return;
        deque.removeFirstOccurrence(group);
        if (deque.isEmpty()) index.remove(edge);
    }

    private static int matchCount(Group group, long r0, long r1, long r2) {
        int hits = 0;
        if (group.openHalfEdges.contains(r0)) hits++;
        if (group.openHalfEdges.contains(r1)) hits++;
        if (group.openHalfEdges.contains(r2)) hits++;
        return hits;
    }

    private static long directedEdge(int from, int to) {
        return ((long) from << 32) | (to & 0xFFFFFFFFL);
    }

    private static long reverseDirected(long edge) {
        int from = (int) (edge >>> 32);
        int to = (int) edge;
        return directedEdge(to, from);
    }

    private static long undirectedEdge(int a, int b) {
        return a < b ? directedEdge(a, b) : directedEdge(b, a);
    }

    private static long undirectedFromDirected(long edge) {
        int a = (int) (edge >>> 32);
        int b = (int) edge;
        return undirectedEdge(a, b);
    }

    private static final class Group {
        int firstIndex;
        int lastIndex;
        final List<Integer> triangles = new ArrayList<>(12);
        final Set<Long> openHalfEdges = new HashSet<>(16);
        final Map<Long, Vec3> openEdgeNormals = new HashMap<>(16);
        final Set<Long> closedEdges = new HashSet<>(16);
        double signedVolume6;
        boolean sealed;
        boolean absorbed;

        Group(int firstIndex) {
            this.firstIndex = firstIndex;
            this.lastIndex = firstIndex;
        }
    }

    private record CellKey(long x, long y, long z) {
    }

    private static final class VertexPool {
        private final List<Vec3> positions = new ArrayList<>();
        private final Map<CellKey, List<Integer>> cells = new HashMap<>();

        Vec3 position(int id) {
            return positions.get(id);
        }

        int index(Vec3 position) {
            if (!Double.isFinite(position.x) || !Double.isFinite(position.y) || !Double.isFinite(position.z)) {
                return -1;
            }
            long cx = (long) Math.floor(position.x / CELL_SIZE);
            long cy = (long) Math.floor(position.y / CELL_SIZE);
            long cz = (long) Math.floor(position.z / CELL_SIZE);
            for (long dx = -1; dx <= 1; dx++) {
                for (long dy = -1; dy <= 1; dy++) {
                    for (long dz = -1; dz <= 1; dz++) {
                        var bucket = cells.get(new CellKey(cx + dx, cy + dy, cz + dz));
                        if (bucket == null) continue;
                        for (int id : bucket) {
                            if (positions.get(id).distanceToSqr(position) <= VERTEX_EPSILON_SQ) return id;
                        }
                    }
                }
            }
            int id = positions.size();
            positions.add(position);
            cells.computeIfAbsent(new CellKey(cx, cy, cz), ignored -> new ArrayList<>(4)).add(id);
            return id;
        }
    }
}
