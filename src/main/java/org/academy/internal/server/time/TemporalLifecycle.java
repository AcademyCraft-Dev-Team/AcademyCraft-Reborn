package org.academy.internal.server.time;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import org.academy.AcademyCraft;
import org.academy.api.server.time.TemporalPauseSource;
import org.academy.api.server.time.TemporalScope;
import org.academy.internal.server.entity.EntityDeathRuntime;
import org.academy.internal.server.entity.EntityExecutionRuntime;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Only explicit fresh spawns and accepted deaths are reversible. Gaps in visibility are not events. */
final class TemporalLifecycle {
    private static final int MAX_EVENTS = 128;
    private static final Set<EntityType<?>> SUPPORTED = Set.of(
            EntityTypes.COW, EntityTypes.PIG, EntityTypes.SHEEP, EntityTypes.CHICKEN, EntityTypes.RABBIT,
            EntityTypes.HUSK, EntityTypes.ZOMBIE, EntityTypes.DROWNED, EntityTypes.SKELETON, EntityTypes.STRAY,
            EntityTypes.SPIDER, EntityTypes.CAVE_SPIDER, EntityTypes.CREEPER);
    private static final Set<EntitySpawnReason> FRESH = Set.of(EntitySpawnReason.NATURAL,
            EntitySpawnReason.BREEDING, EntitySpawnReason.SPAWNER, EntitySpawnReason.COMMAND);
    private final TemporalRuntime runtime;
    private final ServerLevel level;
    private final TemporalScope scope;
    private final Map<UUID, Birth> births = new HashMap<>();
    private final Map<UUID, TemporalDeath> deaths = new HashMap<>();
    private final Map<UUID, Rebound> reborn = new HashMap<>();
    private int skipped;

    TemporalLifecycle(TemporalRuntime runtime, ServerLevel level, TemporalScope scope) {
        this.runtime = runtime;
        this.level = level;
        this.scope = scope;
    }

    int skipped() { return skipped; }

    int recordedId(Entity entity) {
        var binding = reborn.get(entity.getUUID());
        return binding != null && binding.actual == entity.getId() ? binding.recorded : entity.getId();
    }

    boolean pending(UUID id) {
        var death = deaths.get(id);
        return death != null && susceptible(death.actor);
    }

    private boolean susceptible(Entity entity) {
        return !runtime.isImmune(entity, TemporalPauseSource.ACADEMY_PAUSE)
                && !runtime.isRateImmune(entity, TemporalPauseSource.ACADEMY_PAUSE);
    }

    private boolean unsupported(Mob mob) {
        return mob.level() != level || !SUPPORTED.contains(mob.getType()) || mob.isPassenger()
                || (!(scope instanceof TemporalScope.Entities) && runtime.hasSingleTimeline(mob.getUUID()))
                || mob.isVehicle() || mob.isLeashed() || !susceptible(mob)
                || !scope.contains(level.dimension(), mob.position(), mob.getUUID())
                || EntityExecutionRuntime.isTerminal(mob) || EntityExecutionRuntime.isDeathCommit(mob)
                || EntityExecutionRuntime.isPreparing(mob) || EntityDeathRuntime.isLethal(mob);
    }

    private boolean removable(Mob mob) {
        if (unsupported(mob) || mob.hasCustomName() || !mob.isAlive() || mob.isPersistenceRequired()
                || mob.requiresCustomPersistence()) return false;
        for (var slot : EquipmentSlot.values()) {
            if (!mob.getItemBySlot(slot).isEmpty()) return false;
        }
        return true;
    }

    void spawned(long tick, Entity entity) {
        if (!(entity instanceof Mob mob) || mob.getSpawnType() == null
                || !FRESH.contains(mob.getSpawnType()) || !removable(mob)) return;
        if (births.size() >= MAX_EVENTS) {
            skipped++;
            return;
        }
        births.putIfAbsent(mob.getUUID(), new Birth(tick, mob.getId()));
    }

    @Nullable TemporalDeath death(long tick, LivingEntity actor, @Nullable TemporalActorFrame previous) {
        if (!(actor instanceof Mob mob) || previous == null || previous.living() == null
                || previous.motion().entityId() != recordedId(actor) || unsupported(mob)) return null;
        if (actor.getKillCredit() instanceof WitherBoss || !TemporalStatusFrame.supportsDeath(actor)) {
            skipped++;
            return null;
        }
        if (deaths.size() < MAX_EVENTS && !deaths.containsKey(actor.getUUID())) {
            try {
                var death = new TemporalDeath(tick, mob, level);
                deaths.put(actor.getUUID(), death);
                return death;
            } catch (RuntimeException error) {
                AcademyCraft.LOGGER.warn("Could not snapshot dying entity {}", actor.getUUID(), error);
            }
        }
        skipped++;
        return null;
    }

    void validate() {
        for (var death : deaths.values()) {
            death.validate(level, scope, runtime);
        }
    }

    void trim(long first) {
        births.values().removeIf(birth -> birth.tick < first);
        deaths.values().removeIf(death -> death.tick < first);
        reborn.entrySet().removeIf(entry -> {
            var entity = level.getEntity(entry.getKey());
            return entity == null || entity.getId() != entry.getValue().actual;
        });
        validate();
    }

    void branch(long tick) {
        births.values().removeIf(birth -> birth.tick >= tick);
        deaths.values().removeIf(death -> death.tick >= tick);
    }

    void clear() {
        births.clear();
        deaths.clear();
        reborn.clear();
    }

    // Event ticks name the last frame BEFORE the event, not the first frame after it.
    void rewind(long tick, Map<UUID, TemporalActorFrame> frame, Set<UUID> continuous) {
        var spawn = births.entrySet().iterator();
        while (spawn.hasNext()) {
            var entry = spawn.next();
            var birth = entry.getValue();
            if (birth.tick != tick) continue;
            var id = entry.getKey();
            spawn.remove();
            if (!frame.containsKey(id) && continuous.remove(id) && level.getEntity(id) instanceof Mob mob
                    && recordedId(mob) == birth.id && removable(mob)) {
                mob.discard();
                if (!mob.isRemoved()) skipped++;
            } else skipped++;
        }
        var dead = deaths.values().iterator();
        while (dead.hasNext()) {
            var death = dead.next();
            if (death.tick != tick) continue;
            dead.remove();
            var uuid = death.actor.getUUID();
            var state = frame.get(uuid);
            if (state == null || state.living() == null || unsupported(death.actor)) {
                skipped++;
                continue;
            }
            var replacement = death.revive(level, scope, runtime, state);
            if (replacement == null) {
                skipped++;
                continue;
            }
            reborn.put(uuid, new Rebound(replacement.getId(), state.motion().entityId()));
            continuous.add(uuid);
        }
    }

    private record Birth(long tick, int id) {}
    private record Rebound(int actual, int recorded) {}
}
