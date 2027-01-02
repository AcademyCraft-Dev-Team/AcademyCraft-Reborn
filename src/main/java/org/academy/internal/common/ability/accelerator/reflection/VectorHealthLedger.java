package org.academy.internal.common.ability.accelerator.reflection;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.academy.api.server.entity.EntityExecutionService;
import org.academy.api.server.entity.VitalSuppressionService;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.authority.CallerAuthority;
import org.academy.internal.common.world.entity.misaka.protection.MisakaVitalState;
import org.academy.internal.server.entity.EntityDeathRuntime;
import org.academy.mixin.common.LivingHealthDataAccessor;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.DoublePredicate;

/** Per-instance health state for Vector Reflection and fully protected Vector Deviation. */
public final class VectorHealthLedger {
    private static final Logger LOGGER = LoggerFactory.getLogger(VectorHealthLedger.class);
    private static final Map<LivingEntity, Entry> ENTRIES = new IdentityHashMap<>();
    private static final Set<Class<?>> REPORTED_OVERRIDES = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final ThreadLocal<Set<LivingEntity>> AUTHORIZED_WRITES = ThreadLocal.withInitial(
            () -> Collections.newSetFromMap(new IdentityHashMap<>()));

    private VectorHealthLedger() {
    }

    public static void arm(@Nullable LivingEntity entity) {
        if (entity == null) return;
        var entry = find(entity);
        if (entry == null) entry = ensure(entity, rawHealth(entity));
        if (!entry.reflection) {
            entry.reflection = true;
            syncHealth(entity, ProtectedHealthCache.health(entry.packed));
        }
    }

    public static void acquireGuard(LivingEntity entity) {
        // Misaka's authorized health writer already settles HealthLossGuards and owns the accepted value.
        if (MisakaVitalState.protects(entity)) return;
        ensure(entity, rawHealth(entity)).guards++;
    }

    public static void releaseGuard(LivingEntity entity) {
        synchronized (ENTRIES) {
            var entry = ENTRIES.get(entity);
            if (entry != null && entry.guards > 0 && --entry.guards == 0 && !entry.reflection) remove(entity);
        }
    }

    public static boolean hasGuard(LivingEntity entity) {
        var entry = find(entity);
        return entry != null && entry.guards > 0;
    }

    public static boolean isArmed(LivingEntity entity) {
        return find(entity) != null;
    }

    public static boolean isAuthorizedWrite(LivingEntity entity) {
        return AUTHORIZED_WRITES.get().contains(entity);
    }

    public static void disarm(LivingEntity entity) {
        boolean wasReflecting;
        synchronized (ENTRIES) {
            var entry = ENTRIES.get(entity);
            if (entry == null) return;
            wasReflecting = entry.reflection;
            entry.reflection = false;
            if (entry.guards == 0) remove(entity);
        }
        if (wasReflecting) syncHealth(entity, -1.0f);
    }

    public static void disarmSide(boolean clientSide) {
        synchronized (ENTRIES) {
            ENTRIES.keySet().removeIf(entity -> {
                if (entity.level().isClientSide() != clientSide) return false;
                ((Access) entity).academy$setVectorHealth(null);
                return true;
            });
        }
    }

    public static float guardRead(LivingEntity entity, float observedHealth) {
        float protectedHealth = protectedHealth(entity);
        return Float.isNaN(protectedHealth) ? observedHealth : protectedHealth;
    }

    /** Pure read of the last accepted instance value. NaN means reflection is unarmed. */
    public static float protectedHealth(LivingEntity entity) {
        var entry = find(entity);
        float health = entry != null && entry.reflection ? ProtectedHealthCache.health(entry.packed) : Float.NaN;
        if (Float.isNaN(health) && entity.level().isClientSide()) {
            var synchronizedHealth = entity.getExistingDataOrNull(AttachmentTypes.VECTOR_PROTECTED_HEALTH);
            if (synchronizedHealth != null && synchronizedHealth >= 0) health = synchronizedHealth;
        }
        return !Float.isNaN(health) && (EntityExecutionService.isTerminal(entity) || EntityDeathRuntime.isLethal(entity))
                ? 0.0f : health;
    }

    private static volatile boolean readGuardActive;

    public static boolean isReadGuardActive() {
        return readGuardActive;
    }

    /** Called from the NeoForge class processor at every LivingEntity.getHealth return. */
    public static float guardParentRead(LivingEntity entity, float observedHealth) {
        readGuardActive = true;
        if (VitalSuppressionService.isRawRead(entity)) return observedHealth;
        float protectedHealth = protectedHealth(entity);
        if (!Float.isNaN(protectedHealth)) return protectedHealth;
        if (hasGuard(entity) && !EntityExecutionService.isTerminal(entity) && !EntityDeathRuntime.isLethal(entity)) {
            return guardHealth(entity, observedHealth);
        }
        return observedHealth;
    }

    public static float guardFinalHealthRead(LivingEntity entity, float observedHealth) {
        readGuardActive = true;
        if (EntityDeathRuntime.isLethal(entity)) return 0.0f;
        if (VitalSuppressionService.isRawRead(entity)) return observedHealth;
        float protectedHealth = VitalSuppressionService.protectedHealth(entity);
        if (!Float.isNaN(protectedHealth)) return protectedHealth;
        float guarded = guardParentRead(entity, observedHealth);
        float projected = VitalSuppressionService.projectedHealth(entity, guarded);
        return Float.isFinite(projected) ? projected : guarded;
    }

    /** Keeps the last committed value for guard-only entities, including values below one HP. */
    public static float guardHealth(LivingEntity entity, float observed) {
        var entry = find(entity);
        return entry == null || entry.guards == 0 ? observed : ProtectedHealthCache.health(entry.packed);
    }

    public static float boundGuardSubmission(LivingEntity entity, float requested) {
        var maximum = entity.getMaxHealth();
        return Float.isFinite(requested) && Float.isFinite(maximum) && requested <= maximum
                ? Math.max(0.0f, requested) : guardHealth(entity, rawHealth(entity));
    }

    /** The accepted health submission is the only source of new guard ledger values. */
    public static boolean commitGuardSubmission(LivingEntity entity, float health, DoublePredicate writer) {
        var entry = find(entity);
        if (entry == null || entry.guards == 0 || !writer.test(health)) return false;
        entry.packed = ProtectedHealthCache.reconcile(0L, false, health, entity.getMaxHealth());
        return true;
    }

    public static float guardWrite(LivingEntity entity, float requestedHealth) {
        var entry = find(entity);
        if (entry == null) return requestedHealth;
        synchronized (entry) {
            if (AUTHORIZED_WRITES.get().contains(entity)) return requestedHealth;
            if (entity instanceof VectorHealthSnapshot.Receiver && VectorHealthSnapshot.current(entity).active()) {
                return ProtectedHealthCache.health(entry.packed);
            }
            entry.packed = ProtectedHealthCache.reconcile(entry.packed, true,
                    ProtectedHealthCache.health(entry.packed), entity.getMaxHealth());
            var protectedHealth = ProtectedHealthCache.health(entry.packed);
            var maximum = entity.getMaxHealth();
            return Float.isFinite(requestedHealth) && Float.isFinite(maximum)
                    && requestedHealth > protectedHealth && requestedHealth <= maximum
                    ? requestedHealth : protectedHealth;
        }
    }

    public static void recordWrite(LivingEntity entity, float writtenHealth) {
        var entry = find(entity);
        if (entry == null || !entry.reflection || AUTHORIZED_WRITES.get().contains(entity)) return;
        if (entity instanceof VectorHealthSnapshot.Receiver && VectorHealthSnapshot.current(entity).active()) return;
        synchronized (entry) {
            entry.packed = ProtectedHealthCache.reconcile(
                    entry.packed, true, writtenHealth, entity.getMaxHealth());
        }
        syncHealth(entity, ProtectedHealthCache.health(entry.packed));
    }

    /** Permits one synchronous skill-owned reduction and rolls the cache back if it was rejected. */
    public static boolean writeAuthorized(LivingEntity entity, float health, BooleanSupplier writer) {
        if (!isSkillWriter()) return false;
        var entry = find(entity);
        if (entry == null) return writer.getAsBoolean();
        if (!Float.isFinite(health) || health < 0.0f) return false;
        if (health > ProtectedHealthCache.health(entry.packed)) return false;
        return writeSnapshot(entity, entry, health, writer);
    }

    /** Applies a value received by the local player's vanilla health packet handler. */
    public static void applyServerHealth(LivingEntity entity, float health, Runnable writer) {
        if (VectorHealthSnapshot.current(entity).active()) return;
        var entry = find(entity);
        if (entry == null || !entry.reflection || !Float.isFinite(health) || health < 0) {
            writer.run();
            return;
        }
        var caller = CallerAuthority.after(VectorHealthLedger.class, "applyServerHealth");
        if (!caller.isAcademy() || !entity.level().isClientSide()) return;
        writeSnapshot(entity, entry, health, () -> {
            writer.run();
            return Float.compare(rawHealth(entity), health) == 0;
        });
    }

    static void receive(LivingEntity entity, VectorHealthSnapshot snapshot) {
        if (snapshot.active()) arm(entity);
        var entry = find(entity);
        if (entry == null || !entry.reflection) return;
        writeSnapshot(entity, entry, snapshot.health(), () -> {
            entity.getEntityData().set(LivingHealthDataAccessor.academy$healthAccessor(), snapshot.health());
            return true;
        }, snapshot.maximum());
        if (!snapshot.active()) disarm(entity);
    }

    private static boolean writeSnapshot(LivingEntity entity, Entry entry, float health, BooleanSupplier writer) {
        return writeSnapshot(entity, entry, health, writer, Float.NaN);
    }

    private static boolean writeSnapshot(LivingEntity entity, Entry entry, float health, BooleanSupplier writer, float maximum) {
        var authorized = AUTHORIZED_WRITES.get();
        boolean outermost = authorized.add(entity);
        try {
            boolean accepted = writer.getAsBoolean();
            if (accepted) {
                synchronized (entry) {
                    entry.packed = ProtectedHealthCache.reconcile(0L, false, health,
                            Float.isNaN(maximum) ? entity.getMaxHealth() : maximum);
                }
                syncHealth(entity, ProtectedHealthCache.health(entry.packed));
            }
            return accepted;
        } finally {
            if (outermost) {
                authorized.remove(entity);
                if (authorized.isEmpty()) AUTHORIZED_WRITES.remove();
            }
        }
    }

    public static void repair(LivingEntity entity) {
        var entry = find(entity);
        if (entry == null) return;
        var actual = rawHealth(entity);
        if (entity instanceof VectorHealthSnapshot.Receiver) {
            var snapshot = VectorHealthSnapshot.current(entity);
            if (snapshot.active()) {
                if (actual != snapshot.health() || ProtectedHealthCache.health(entry.packed) != snapshot.health()) {
                    receive(entity, snapshot);
                }
                return;
            }
        }
        float protectedHealth;
        float maximum = entity.getMaxHealth();
        synchronized (entry) {
            entry.packed = ProtectedHealthCache.reconcile(entry.packed, true,
                    ProtectedHealthCache.health(entry.packed), maximum);
            protectedHealth = ProtectedHealthCache.health(entry.packed);
        }
        if (entry.reflection) syncHealth(entity, protectedHealth);
        if (!Float.isFinite(actual) || actual < protectedHealth || entry.reflection && actual > maximum) {
            entity.getEntityData().set(LivingHealthDataAccessor.academy$healthAccessor(), protectedHealth);
        }
    }

    private static float rawHealth(LivingEntity entity) {
        return entity.getEntityData().get(LivingHealthDataAccessor.academy$healthAccessor());
    }

    private static void syncHealth(LivingEntity entity, float health) {
        if (entity.level().isClientSide() || entity instanceof ServerPlayer player
                && (player.connection == null || player.hasDisconnected())) return;
        if (entity instanceof ServerPlayer owner) {
            if (EntityExecutionService.isTerminal(owner) || EntityDeathRuntime.isLethal(owner)) {
                VectorHealthSnapshot.endForDeath(owner);
                health = -1.0f;
            } else {
                VectorHealthSnapshot.publish(owner, health < 0 ? rawHealth(owner) : health, health >= 0);
            }
        }
        var type = AttachmentTypes.VECTOR_PROTECTED_HEALTH.get();
        var current = entity.getExistingDataOrNull(type);
        if (current != null ? Float.compare(current, health) == 0 : health < 0) return;
        entity.setData(type, health);
    }

    private static Entry ensure(LivingEntity entity, float observedHealth) {
        synchronized (ENTRIES) {
            var existing = ENTRIES.get(entity);
            if (existing != null) {
                ((Access) entity).academy$setVectorHealth(existing);
                return existing;
            }
            reportGetterOverride(entity.getClass());
            var created = new Entry(entity, ProtectedHealthCache.reconcile(
                    0L, false, observedHealth, entity.getMaxHealth()));
            ENTRIES.put(entity, created);
            ((Access) entity).academy$setVectorHealth(created);
            return created;
        }
    }

    private static void reportGetterOverride(Class<?> actualType) {
        if (REPORTED_OVERRIDES.contains(actualType)) return;
        for (var type = actualType; type != null && type != ServerPlayer.class
                && !type.getName().equals("net.minecraft.client.player.LocalPlayer");
             type = type.getSuperclass()) {
            try {
                if (type.getDeclaredMethod("getHealth").getReturnType() != float.class) continue;
                REPORTED_OVERRIDES.add(actualType);
                LOGGER.warn("Vector health guard may be bypassed by {}.getHealth if it skips LivingEntity.getHealth",
                        type.getName());
                return;
            } catch (NoSuchMethodException ignored) {
            }
        }
    }

    private static @Nullable Entry find(LivingEntity entity) {
        if (!(entity instanceof Access access)) return null;
        var cached = access.academy$getVectorHealth();
        if (cached != null && cached.owner == entity && (cached.reflection || cached.guards > 0)) return cached;
        if (cached == null && !(entity instanceof Player)) return null;
        synchronized (ENTRIES) {
            var current = ENTRIES.get(entity);
            if (current != cached) access.academy$setVectorHealth(current);
            return current;
        }
    }

    private static void remove(LivingEntity entity) {
        ENTRIES.remove(entity);
        ((Access) entity).academy$setVectorHealth(null);
    }

    private static boolean isSkillWriter() {
        var caller = CallerAuthority.after(VectorHealthLedger.class, "writeAuthorized");
        var type = caller.declaringClass();
        return type != null && caller.isAcademy() && !caller.merged()
                && (caller.isOriginalClass(VectorReflection.Server.class)
                || type.getName().equals("org.academy.internal.client.ability.VectorReflectionClientRuntime"));
    }

    public interface Access {
        @Nullable Entry academy$getVectorHealth();
        void academy$setVectorHealth(@Nullable Entry entry);
    }

    public static final class Entry {
        private final LivingEntity owner;
        private volatile long packed;
        private volatile boolean reflection;
        private volatile int guards;

        private Entry(LivingEntity owner, long packed) {
            this.owner = owner;
            this.packed = packed;
        }
    }
}
