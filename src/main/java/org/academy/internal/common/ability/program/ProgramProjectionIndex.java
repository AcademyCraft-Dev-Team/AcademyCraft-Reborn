package org.academy.internal.common.ability.program;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.Projectile;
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
    static final int RESULT_LIMIT = ProgramFactor.Collection.MAX_MEMBERS;
    static final int DISTANT_VISITS = 512;
    static final int PLAYER_VISITS = 2_048;
    static final int SERVER_VISITS = 16_384;
    private static final NavigableMap<UUID, WeakReference<Entity>> LOADED = new TreeMap<>();
    private static final Map<Class<?>, NavigableMap<UUID, WeakReference<Entity>>> BY_CLASS = Map.of(
            LivingEntity.class, new TreeMap<>(), Projectile.class, new TreeMap<>(),
            ItemEntity.class, new TreeMap<>(), ExperienceOrb.class, new TreeMap<>());
    private static final Map<ServerLevel, Set<org.academy.internal.common.world.entity.skill.HighSpeedJetNozzle>> NOZZLES =
            new WeakHashMap<>();
    private static final Map<ServerPlayer, Map<Class<?>, UUID>> DISTANT_START = new WeakHashMap<>();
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
            var reference = new WeakReference<>(entity);
            LOADED.put(entity.getUUID(), reference);
            var group = group(entity.getClass());
            if (group != Entity.class) BY_CLASS.get(group).put(entity.getUUID(), reference);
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
        var group = group(entity.getClass());
        if (group != Entity.class) BY_CLASS.get(group).computeIfPresent(entity.getUUID(),
                (id, current) -> current.get() == entity ? null : current);
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        LOADED.clear();
        BY_CLASS.values().forEach(Map::clear);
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
                                    double radius, @Nullable Vec3 direction, SpatialSelection selection) {
        if (!point.blockAvailable(player, false)) return List.of();
        var results = new ArrayList<ProgramFactor>();
        var level = point.level();
        var origin = point.origin();
        if (selection.entityClass() == net.minecraft.world.entity.player.Player.class) {
            for (var candidate : level.players()) {
                if (!take(player)) break;
                var offset = candidate.position().subtract(origin);
                if (offset.lengthSqr() > radius * radius || direction != null && direction.dot(offset) < 0
                        || !selection.test(candidate)) continue;
                var projection = ProgramProjection.targetAny(player, level, origin, candidate);
                if (projection != null) results.add(handles.issue(projection));
                if (results.size() == RESULT_LIMIT) break;
            }
            return results;
        }
        var localRadius = Math.min(radius, ProjectedQuery.SEARCH_LIMIT);
        var box = new AABB(origin, origin).inflate(localRadius);
        level.getEntities().get(EntityTypeTest.forClass(selection.entityClass()), box, entity -> {
            if (!take(player)) return ABORT;
            var offset = entity.position().subtract(origin);
            if (offset.lengthSqr() > localRadius * localRadius || direction != null && direction.dot(offset) < 0
                    || !selection.test(entity)) return CONTINUE;
            var projection = ProgramProjection.targetAny(player, level, origin, entity);
            if (projection != null) results.add(handles.issue(projection));
            return results.size() == RESULT_LIMIT ? ABORT : CONTINUE;
        });
        if (radius > localRadius && results.size() < RESULT_LIMIT) {
            distant(player, level, origin, localRadius, radius, selection.entityClass(), candidate -> {
                var offset = candidate.position().subtract(origin);
                if ((direction == null || direction.dot(offset) >= 0) && selection.test(candidate)) {
                    var projection = ProgramProjection.targetAny(player, level, origin, candidate);
                    if (projection != null) results.add(handles.issue(projection));
                }
                return results.size() < RESULT_LIMIT;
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
        distant(actor, level, center, inner, outer, Entity.class, acceptMore);
    }

    private static Class<?> group(Class<?> type) {
        for (var group : BY_CLASS.keySet()) if (group.isAssignableFrom(type)) return group;
        return Entity.class;
    }

    public static void distant(ServerPlayer actor, ServerLevel level, Vec3 center, double inner, double outer,
                        Class<?> type, java.util.function.Predicate<Entity> acceptMore) {
        if (!ProgramSpacePolicy.canProject(actor)) return;
        var group = group(type);
        var index = BY_CLASS.getOrDefault(group, LOADED);
        var starts = DISTANT_START.computeIfAbsent(actor, _ -> new HashMap<>());
        var last = starts.get(group);
        var entries = (last == null ? index : index.tailMap(last, false)).entrySet().iterator();
        // Reserve budget for subsequent nodes; repeated queries can advance beyond a busy first page.
        for (int visited = 0; visited < DISTANT_VISITS && entries.hasNext() && take(actor); visited++) {
            var entry = entries.next();
            last = entry.getKey();
            var entity = entry.getValue().get();
            if (entity == null || entity.level() != level) continue;
            var distance = entity.position().distanceToSqr(center);
            if (distance > inner * inner && distance <= outer * outer && !acceptMore.test(entity)) break;
        }
        if (entries.hasNext() && last != null) starts.put(group, last);
        else starts.remove(group);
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
            if (count >= PLAYER_VISITS || total >= SERVER_VISITS) return false;
            used.put(player, count + 1);
            total++;
            return true;
        }
    }
}
