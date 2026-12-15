package org.academy.internal.common.ability.program;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.server.ability.program.ProgramSpacePolicy;
import org.jspecify.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.*;

import static net.minecraft.util.AbortableIterationConsumer.Continuation.ABORT;
import static net.minecraft.util.AbortableIterationConsumer.Continuation.CONTINUE;

/** Explicit, bounded queries only. Never iterate server levels or request chunks to populate the index. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class ProgramProjectionIndex {
    static final int PAGE = 64;
    private static final NavigableMap<UUID, WeakReference<Entity>> LOADED = new TreeMap<>();
    private static final Map<ServerLevel, Set<org.academy.internal.common.world.entity.skill.HighSpeedJetNozzle>> NOZZLES =
            new WeakHashMap<>();
    private static final Map<ServerPlayer, UUID> DISTANT_START = new WeakHashMap<>();
    private static final Budget BUDGET = new Budget();

    private ProgramProjectionIndex() {}

    @SubscribeEvent
    public static void join(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var entity = event.getEntity();
        if (entity instanceof org.academy.internal.common.world.entity.skill.HighSpeedJetNozzle nozzle) {
            NOZZLES.computeIfAbsent(level, ignored -> Collections.newSetFromMap(new WeakHashMap<>())).add(nozzle);
        }
        if (ProgramSpacePolicy.installed() && !entity.isSpectator()) {
            LOADED.put(entity.getUUID(), new WeakReference<>(entity));
        }
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var entity = event.getEntity();
        if (entity instanceof org.academy.internal.common.world.entity.skill.HighSpeedJetNozzle nozzle) {
            var set = NOZZLES.get(level);
            if (set != null) set.remove(nozzle);
        }
        if (!ProgramSpacePolicy.installed()) return;
        LOADED.computeIfPresent(entity.getUUID(), (id, current) -> current.get() == entity ? null : current);
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        LOADED.clear();
        NOZZLES.clear();
        DISTANT_START.clear();
        BUDGET.reset(-1);
    }

    /** Authoritative index of loaded owned jet nozzles in a level, independent of discovery budgets. */
    public static List<org.academy.internal.common.world.entity.skill.HighSpeedJetNozzle> ownedNozzles(
            ServerLevel level, ServerPlayer player
    ) {
        var set = NOZZLES.get(level);
        if (set == null || set.isEmpty()) return List.of();
        set.removeIf(nozzle -> nozzle.isRemoved() || nozzle.level() != level);
        var result = new ArrayList<org.academy.internal.common.world.entity.skill.HighSpeedJetNozzle>();
        for (var nozzle : set) {
            if (nozzle.isOwnedBy(player) && ProgramProjection.loaded(level, nozzle.blockPosition()) != null) {
                result.add(nozzle);
            }
        }
        return result;
    }

    static List<ProgramFactor> near(ServerPlayer player, ProgramProjection.Handles handles, ProgramProjection point,
                                    double radius, @Nullable Vec3 direction) {
        if (!point.blockAvailable(player, false)) return List.of();
        var results = new ArrayList<ProgramFactor>();
        var level = point.level();
        var origin = point.origin();
        var localRadius = Math.min(radius, ProjectedQuery.SEARCH_LIMIT);
        var box = new AABB(origin, origin).inflate(localRadius);
        level.getEntities().get(EntityTypeTest.forClass(Entity.class), box, entity -> {
            if (!take(player)) return ABORT;
            var offset = entity.position().subtract(origin);
            if (offset.lengthSqr() > localRadius * localRadius || direction != null && direction.dot(offset) < 0) return CONTINUE;
            var projection = ProgramProjection.targetAny(player, level, origin, entity);
            if (projection != null) results.add(handles.issue(projection));
            return results.size() == PAGE ? ABORT : CONTINUE;
        });
        if (radius > localRadius && results.size() < PAGE) {
            distant(player, level, origin, localRadius, radius, candidate -> {
                var offset = candidate.position().subtract(origin);
                if (direction == null || direction.dot(offset) >= 0) {
                    var projection = ProgramProjection.targetAny(player, level, origin, candidate);
                    if (projection != null) results.add(handles.issue(projection));
                }
                return results.size() < PAGE;
            });
        }
        return results;
    }

    static Page list(ServerPlayer player, ProgramProjection.Handles handles, Filter filter, String continuation) {
        if (!ProgramSpacePolicy.canProject(player)) return new Page(List.of(), "");
        var cursor = handles.cursors.resume(filter, continuation);
        var view = cursor.last == null ? LOADED : LOADED.tailMap(cursor.last, false);
        var iterator = view.entrySet().iterator();
        var results = new ArrayList<ProgramFactor>();
        var last = cursor.last;
        while (iterator.hasNext() && results.size() < PAGE && take(player)) {
            var entry = iterator.next();
            last = entry.getKey();
            var entity = entry.getValue().get();
            if (entity == null || !(entity.level() instanceof ServerLevel level)
                    || filter.dimension != null && !level.dimension().identifier().equals(filter.dimension)
                    || filter.type != null && !entity.getType().builtInRegistryHolder().is(filter.type)) continue;
            var projection = ProgramProjection.targetAny(player, level, entity.position(), entity);
            if (projection != null) results.add(handles.issue(projection));
        }
        return new Page(results, iterator.hasNext() ? handles.cursors.save(new Cursor(filter, last)) : "");
    }

    static boolean take(ServerPlayer player) {
        return BUDGET.take(player.getUUID(), player.level().getServer().getTickCount());
    }

    /** Skip the already queried neighborhood. The shared per-tick budget bounds even an infinite radius. */
    public static void distant(ServerPlayer actor, ServerLevel level, Vec3 center, double inner, double outer,
                        java.util.function.Predicate<Entity> acceptMore) {
        if (!ProgramSpacePolicy.canProject(actor)) return;
        var last = DISTANT_START.get(actor);
        var entries = (last == null ? LOADED : LOADED.tailMap(last, false)).entrySet().iterator();
        // Reserve budget for subsequent nodes; repeated queries can advance beyond a busy first page.
        for (int visited = 0; visited < PAGE && entries.hasNext() && take(actor); visited++) {
            var entry = entries.next();
            last = entry.getKey();
            var entity = entry.getValue().get();
            if (entity == null || entity.level() != level) continue;
            var distance = entity.position().distanceToSqr(center);
            if (distance > inner * inner && distance <= outer * outer && !acceptMore.test(entity)) break;
        }
        if (entries.hasNext() && last != null) DISTANT_START.put(actor, last);
        else DISTANT_START.remove(actor);
    }

    record Page(List<ProgramFactor> values, String cursor) {}
    record Filter(@Nullable Identifier dimension, @Nullable Identifier type) {}
    record Cursor(Filter filter, @Nullable UUID last) {}

    static final class Cursors {
        private final LinkedHashMap<String, Cursor> values = new LinkedHashMap<>();

        String save(Cursor cursor) {
            if (values.size() >= PAGE) values.pollFirstEntry();
            var id = UUID.randomUUID().toString();
            values.put(id, cursor);
            return id;
        }

        Cursor resume(Filter filter, String id) {
            if (id.isEmpty()) return new Cursor(filter, null);
            var cursor = values.remove(id);
            if (cursor == null || !cursor.filter.equals(filter)) throw ProgramProjection.unavailable();
            return cursor;
        }
    }

    static final class Budget {
        private final Map<UUID, Integer> used = new HashMap<>();
        private int tick, total;

        void reset(int now) {
            tick = now;
            total = 0;
            used.clear();
        }

        boolean take(UUID player, int now) {
            if (now != tick) reset(now);
            int count = used.getOrDefault(player, 0);
            if (count >= 256 || total >= 4096) return false;
            used.put(player, count + 1);
            total++;
            return true;
        }
    }
}
