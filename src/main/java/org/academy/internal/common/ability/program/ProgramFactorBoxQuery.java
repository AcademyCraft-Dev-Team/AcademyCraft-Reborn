package org.academy.internal.common.ability.program;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramStructureReference;
import org.academy.api.common.ability.program.ProgramVector;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.api.server.ability.program.PrecisionOperationAreas.Sphere;
import org.academy.internal.common.structure.space.LoadedStructureProximity;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;

final class ProgramFactorBoxQuery {
    private static final int RESULT_LIMIT = ProgramFactor.Collection.MAX_MEMBERS;
    private static final Pager<BlockPos> BLOCKS = new Pager<>(pages -> pages.blocks);
    private static final Pager<String> IDENTITIES = new Pager<>(pages -> pages.identities);

    private record Selection(UUID program, int slot, List<String> path, int node, int branch, Identifier dimension,
                             AABB bounds, double radius, String kind, boolean includeAir) {}

    private record PageStart<K>(@Nullable K cursor) {
    }

    static final class Pages {
        private final Cache<Selection, PageStart<BlockPos>> blocks = CacheBuilder.newBuilder().maximumSize(256).build();
        private final Cache<Selection, PageStart<String>> identities = CacheBuilder.newBuilder().maximumSize(256).build();
    }

    private ProgramFactorBoxQuery() {
    }

    static List<ProgramFactor> run(ServerPlayer player, String kind, boolean includeAir, ProgramVector first, ProgramVector second) {
        return run(null, player, new ProgramFactorSpatialNodes.BoxConfiguration(kind, includeAir), first, second);
    }

    static List<ProgramFactor> run(@Nullable ProgramVmContext context, ServerPlayer player, ProgramFactorSpatialNodes.BoxConfiguration config,
                                   ProgramVector first, ProgramVector second) {
        var kind = config.kind();
        var includeAir = config.includeAir();
        var selection = context == null ? new SpatialSelection(-1) : SpatialSelection.forQuery(context);
        if (kind.equals("entity")) selection.type(config.type().wireName());
        var from = new Vec3(first.x(), first.y(), first.z());
        var to = new Vec3(second.x(), second.y(), second.z());
        var area = ProgramReach.query(player).resolve();
        var local = player.level().dimension().identifier();
        var startAddress = first.position(local);
        var endAddress = second.position(local);
        if (!startAddress.dimension().equals(endAddress.dimension())) {
            throw new ProgramActionFailure(ProgramVmDiagnostic.VOLUME_CROSS_DIMENSION, "to", null);
        }
        var sphere = area.spheres().stream()
                .filter(candidate -> candidate.contains(from) && candidate.contains(to))
                .findFirst().orElse(null);
        var box = new AABB(from, to);
        if (!player.isAlive() || player.isRemoved()) return List.of();
        if (sphere == null || !local.equals(startAddress.dimension())) {
            if (context == null) throw new IllegalArgumentException("Query corners must share an allowed area");
            var level = ProgramProjection.requirePoint(player, startAddress).level();
            ProgramProjection.requirePoint(player, endAddress);
            if (from.distanceTo(to) > ProjectedQuery.SEARCH_LIMIT * 2) {
                throw new ProgramActionFailure(ProgramVmDiagnostic.VOLUME_TOO_LARGE, "to", null);
            }
            if (kind.equals("entity")) {
                return ProjectedQuery.entities(context, player, level, box, area, selection.entityClass(),
                        e -> contains(box, e.position()) && selection.test(e));
            }
            if (kind.equals("structure") && local.equals(startAddress.dimension())) {
                var center = box.getCenter();
                var halfDiagonal = from.distanceTo(to) * 0.5 + 1.0;
                var targets = LoadedStructureProximity.intersecting(level, box, center, halfDiagonal).stream()
                        .filter(hit -> {
                            var pos = BlockPos.containing(hit.closestPoint());
                            return ProgramProjection.loaded(level, pos) != null && level.mayInteract(player, pos);
                        })
                        .map(hit -> new Target(hit.reference().backend() + "/" + hit.reference().id(),
                                new ProgramFactor.Structure(new ProgramStructureReference(hit.reference(), hit.runtimeId())),
                                hit.distance()))
                        .filter(target -> selection.accepts(((ProgramFactor.Structure) target.value()).value()))
                        .sorted(Comparator.comparing(Target::key))
                        .toList();
                return IDENTITIES.read(context, player, level, kind, box, halfDiagonal, false,
                        (start, result) -> select(targets, start, result));
            }
            if (!kind.equals("block")) throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_TYPE_UNSUPPORTED, "from", null);
            return blockPage(context, player, level, box, null, includeAir, selection);
        }
        var origin = sphere.center();
        var radius = sphere.radius();
        return switch (kind) {
            case "entity", "structure" -> {
                var targets = kind.equals("entity") ? entities(player, box, sphere, selection)
                        : LoadedStructureProximity.intersecting(player.level(), box, origin, radius).stream()
                        .filter(hit -> selection.accepts(new ProgramStructureReference(hit.reference(), hit.runtimeId())))
                        .map(hit -> new Target(hit.reference().backend() + "/" + hit.reference().id(),
                                new ProgramFactor.Structure(new ProgramStructureReference(hit.reference(), hit.runtimeId())),
                                hit.distance())).toList();
                var ordered = targets.stream().sorted(Comparator.comparing(Target::key)).toList();
                yield IDENTITIES.read(context, player, player.level(), kind, box, radius, false,
                        (start, result) -> select(ordered, start, result));
            }
            case "block" -> blockPage(context, player, player.level(), box, sphere, includeAir, selection);
            default -> throw new IllegalArgumentException("Unknown spatial target kind");
        };
    }

    static AABB bounds(Vec3 origin, double radius, ProgramVector first, ProgramVector second) {
        var from = new Vec3(first.x(), first.y(), first.z());
        var to = new Vec3(second.x(), second.y(), second.z());
        if (!ServerProgramTargetResolver.isWithinRadius(origin, from, radius)
                || !ServerProgramTargetResolver.isWithinRadius(origin, to, radius)) {
            throw new IllegalArgumentException("Query corner is outside the allowed area");
        }
        return new AABB(from, to);
    }

    static boolean contains(AABB box, Vec3 point) {
        return point.x >= box.minX && point.x <= box.maxX && point.y >= box.minY && point.y <= box.maxY
                && point.z >= box.minZ && point.z <= box.maxZ;
    }

    private record Target(String key, ProgramFactor value, double distance) {}

    private static @Nullable String select(List<Target> ordered, @Nullable String start, List<ProgramFactor> result) {
        int first = 0;
        while (start != null && first < ordered.size() && ordered.get(first).key().compareTo(start) < 0) first++;
        int end = first + Math.min(RESULT_LIMIT, ordered.size() - first);
        // Membership follows stable identities even when structures move. Within each page
        // structures retain nearest-first order, with identity as the tiebreaker.
        ordered.subList(first, end).stream().sorted(Comparator.comparingDouble(Target::distance))
                .map(Target::value).forEachOrdered(result::add);
        return end < ordered.size() ? ordered.get(end).key() : null;
    }

    private static List<Target> entities(ServerPlayer player, AABB box,
                                        Sphere sphere, SpatialSelection selection) {
        var candidates = SpatialSelection.local(player, box.inflate(1.0E-7), selection,
                entity -> entity.isAlive() && !entity.isRemoved() && !entity.isSpectator()
                        && contains(box, entity.position())
                        && sphere.contains(entity.position())
                        && !PvpSetting.shouldPrevent(player, entity));
        return candidates.stream().map(entity -> new Target(entity.getUUID().toString(),
                new ProgramFactor.Entity(entity.getUUID()), 0)).toList();
    }

    private static List<ProgramFactor> blockPage(@Nullable ProgramVmContext context, ServerPlayer player, ServerLevel level, AABB box,
                                                @Nullable Sphere sphere,
                                                boolean includeAir, SpatialSelection selection) {
        var minimum = BlockPos.containing(box.minX, box.minY, box.minZ);
        var maximum = BlockPos.containing(box.maxX, box.maxY, box.maxZ);
        var cells = new AABB(minimum.getX(), minimum.getY(), minimum.getZ(), maximum.getX(), maximum.getY(), maximum.getZ());
        return BLOCKS.read(context, player, level, "block", cells, sphere == null ? 0 : sphere.radius(), includeAir,
                (start, result) -> scan(context, player, level, minimum, maximum, sphere, includeAir, start, result, selection));
    }

    private interface Scan<K> {
        @Nullable K read(@Nullable K start, List<ProgramFactor> result);
    }

    private static final class Pager<K> {
        private final Cache<ServerPlayer, Cache<Selection, K>> players = CacheBuilder.newBuilder().weakKeys().build();
        private final Function<Pages, Cache<Selection, PageStart<K>>> startsFor;

        Pager(Function<Pages, Cache<Selection, PageStart<K>>> startsFor) {
            this.startsFor = startsFor;
        }

        List<ProgramFactor> read(@Nullable ProgramVmContext context, ServerPlayer player, ServerLevel level, String kind, AABB bounds,
                                 double radius, boolean includeAir, Scan<K> scan) {
            var result = new ArrayList<ProgramFactor>();
            var invocation = context == null ? null : context.attachment(ProgramExecutionFrame.class)
                    .flatMap(ProgramExecutionFrame::invocation).orElse(null);
            if (invocation == null) {
                scan.read(null, result);
                return result;
            }
            var key = new Selection(invocation.programId(), invocation.slot(), context.packagePath(), context.nodeId(),
                    context.selection == null ? context.nodeId() : context.selection.branch,
                    level.dimension().identifier(), bounds, radius, kind, includeAir);
            var starts = startsFor.apply(invocation.boxPages());
            var saved = starts.getIfPresent(key);
            if (saved != null) {
                scan.read(saved.cursor(), result);
                return result;
            }
            var next = players.asMap().computeIfAbsent(player, ignored -> CacheBuilder.newBuilder().maximumSize(256).build());
            var start = next.getIfPresent(key);
            var following = scan.read(start, result);
            if (start != null && result.isEmpty()) {
                start = null;
                following = scan.read(null, result);
            }
            starts.put(key, new PageStart<>(start));
            if (following == null) next.invalidate(key);
            else next.put(key, following);
            return result;
        }
    }

    private static @Nullable BlockPos scan(@Nullable ProgramVmContext context, ServerPlayer player, ServerLevel level,
                                          BlockPos minimum, BlockPos maximum, @Nullable Sphere sphere,
                                          boolean includeAir, @Nullable BlockPos start, List<ProgramFactor> result, SpatialSelection selection) {
        int remaining = NearbyBlockQuery.SCAN_LIMIT;
        var air = new ArrayList<ProgramFactor>();
        var minimumY = Math.max(minimum.getY(), level.getMinY());
        var maximumY = Math.min(maximum.getY(), level.getMaxY());
        int firstChunkX = (start == null ? minimum : start).getX() >> 4;
        for (int chunkX = firstChunkX; chunkX <= maximum.getX() >> 4; chunkX++) {
            int firstChunkZ = (start != null && chunkX == firstChunkX ? start : minimum).getZ() >> 4;
            for (int chunkZ = firstChunkZ; chunkZ <= maximum.getZ() >> 4; chunkZ++) {
                var chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
                if (chunk == null) continue;
                var sections = chunk.getSections();
                int startX = Math.max(minimum.getX(), chunkX << 4);
                int endX = Math.min(maximum.getX(), (chunkX << 4) + 15);
                int startZ = Math.max(minimum.getZ(), chunkZ << 4);
                int endZ = Math.min(maximum.getZ(), (chunkZ << 4) + 15);
                boolean resume = start != null && chunkX == firstChunkX && chunkZ == firstChunkZ;
                int firstY = resume ? start.getY() : minimumY;
                for (int baseY = firstY & ~15; baseY <= maximumY; baseY += 16) {
                    var section = sections[(baseY - level.getMinY()) >> 4];
                    boolean onlyAir = section.hasOnlyAir();
                    if (onlyAir && !includeAir || !selection.mayMatch(section)) continue;
                    for (int y = Math.max(baseY, firstY); y <= Math.min(baseY + 15, maximumY); y++) {
                        boolean firstRow = resume && y == firstY;
                        for (int z = firstRow ? start.getZ() : startZ; z <= endZ; z++) {
                            for (int x = firstRow && z == start.getZ() ? start.getX() : startX; x <= endX; x++) {
                                var state = section.getBlockState(x & 15, y & 15, z & 15);
                                boolean empty = state.isAir();
                                if (empty && !includeAir) continue;
                                if (selection.filtersBlocks()) {
                                    if (remaining-- <= 0) {
                                        result.addAll(air);
                                        return new BlockPos(x, y, z);
                                    }
                                    if (!selection.accepts(new ProgramFactorSpatialNodes.BlockTarget(level, new BlockPos(x, y, z), state))) continue;
                                }
                                var point = new Vec3(x + .5, y + .5, z + .5);
                                if (sphere != null && !sphere.contains(point)) continue;
                                if (result.size() + air.size() == RESULT_LIMIT) {
                                    result.addAll(air);
                                    return new BlockPos(x, y, z);
                                }
                                var output = empty ? air : result;
                                if (sphere == null) {
                                    if (!ProgramProjectionIndex.take(player)) {
                                        result.addAll(air);
                                        return new BlockPos(x, y, z);
                                    }
                                    var handle = ProgramProjection.at(player, new ProgramWorldPosition(
                                            level.dimension().identifier(), point.x, point.y, point.z));
                                    if (handle != null) {
                                        output.add(ProgramProjection.handles(Objects.requireNonNull(context)).issue(handle));
                                    }
                                } else output.add(new ProgramFactor.Vector(new ProgramVector(point.x, point.y, point.z)));
                            }
                        }
                    }
                }
            }
        }
        result.addAll(air);
        return null;
    }
}
