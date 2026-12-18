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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.DoublePredicate;

public final class VectorHealthLedger {
    private static final Logger LOGGER = LoggerFactory.getLogger(VectorHealthLedger.class);
    private static final Map<LivingEntity, Entry> ENTRIES = new IdentityHashMap<>();
    private static final Set<Class<?>> REPORTED_OVERRIDES = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final ThreadLocal<Set<LivingEntity>> AUTHORIZED_WRITES = ThreadLocal.withInitial(
            () -> Collections.newSetFromMap(new IdentityHashMap<>()));
    private static volatile boolean readGuardActive;

    private VectorHealthLedger() {
    }

    public static void arm(LivingEntity entity) {
        if (entity == null) return;
        var entry = find(entity);
        if (entry == null) entry = ensure(entity, rawHealth(entity));
        if (!entry.reflection) {
            entry.reflection = true;
            syncHealth(entity, ProtectedHealthCache.health(entry.packed));
        }
    }

    public static void acquireGuard(LivingEntity entity) {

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

    private static void markReadGuardActive() {
        readGuardActive = true;
    }

    public static boolean isReadGuardActive() {
        return readGuardActive;
    }

    public static float guardParentRead(LivingEntity entity, float observedHealth) {
        if (VitalSuppressionService.isRawRead(entity)) return observedHealth;
        float protectedHealth = protectedHealth(entity);
        if (!Float.isNaN(protectedHealth)) return protectedHealth;
        if (hasGuard(entity) && !EntityExecutionService.isTerminal(entity) && !EntityDeathRuntime.isLethal(entity)) {
            return guardHealth(entity, observedHealth);
        }
        return observedHealth;
    }

    public static float guardFinalHealthRead(LivingEntity entity, float observedHealth) {
        if (EntityDeathRuntime.isLethal(entity)) return 0.0f;
        if (VitalSuppressionService.isRawRead(entity)) return observedHealth;
        float protectedHealth = VitalSuppressionService.protectedHealth(entity);
        if (!Float.isNaN(protectedHealth)) return protectedHealth;
        float guarded = guardParentRead(entity, observedHealth);
        float projected = VitalSuppressionService.projectedHealth(entity, guarded);
        return Float.isFinite(projected) ? projected : guarded;
    }

    public static float guardHealth(LivingEntity entity, float observed) {
        var entry = find(entity);
        return entry == null || entry.guards == 0 ? observed : ProtectedHealthCache.health(entry.packed);
    }

    public static float boundGuardSubmission(LivingEntity entity, float requested) {
        var maximum = entity.getMaxHealth();
        return Float.isFinite(requested) && Float.isFinite(maximum) && requested <= maximum
                ? Math.max(0.0f, requested) : guardHealth(entity, rawHealth(entity));
    }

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
        synchronized (entry) {
            entry.packed = ProtectedHealthCache.reconcile(
                    entry.packed, true, writtenHealth, entity.getMaxHealth());
        }
        syncHealth(entity, ProtectedHealthCache.health(entry.packed));
    }

    public static boolean writeAuthorized(LivingEntity entity, float health, BooleanSupplier writer) {
        if (!isSkillWriter()) return false;
        var entry = find(entity);
        if (entry == null) return writer.getAsBoolean();
        if (!Float.isFinite(health) || health < 0.0f) return false;
        if (health > ProtectedHealthCache.health(entry.packed)) return false;
        return writeSnapshot(entity, entry, health, writer);
    }

    public static void applyServerHealth(LivingEntity entity, float health, Runnable writer) {
        var caller = CallerAuthority.after(VectorHealthLedger.class, "applyServerHealth");
        if (!caller.isAcademy() || !entity.level().isClientSide()) return;
        var entry = find(entity);
        if (entry == null || !entry.reflection || !Float.isFinite(health) || health < 0) {
            writer.run();
            return;
        }
        writeSnapshot(entity, entry, health, () -> {
            writer.run();
            return Float.compare(rawHealth(entity), health) == 0;
        });
    }

    private static boolean writeSnapshot(LivingEntity entity, Entry entry, float health, BooleanSupplier writer) {
        var authorized = AUTHORIZED_WRITES.get();
        boolean outermost = authorized.add(entity);
        try {
            boolean accepted = writer.getAsBoolean();
            if (accepted) {
                synchronized (entry) {
                    entry.packed = ProtectedHealthCache.reconcile(0L, false, health, entity.getMaxHealth());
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
        float protectedHealth;
        synchronized (entry) {
            entry.packed = ProtectedHealthCache.reconcile(entry.packed, true,
                    ProtectedHealthCache.health(entry.packed), entity.getMaxHealth());
            protectedHealth = ProtectedHealthCache.health(entry.packed);
        }
        if (entry.reflection) syncHealth(entity, protectedHealth);
        if (!Float.isFinite(actual) || actual < protectedHealth) {
            entity.getEntityData().set(net.minecraft.world.entity.LivingEntity.DATA_HEALTH_ID, protectedHealth);
        }
    }

    private static float rawHealth(LivingEntity entity) {
        return entity.getEntityData().get(net.minecraft.world.entity.LivingEntity.DATA_HEALTH_ID);
    }

    private static void syncHealth(LivingEntity entity, float health) {
        if (entity.level().isClientSide() || entity instanceof ServerPlayer player
                && (player.connection == null || player.hasDisconnected())) return;
        var type = AttachmentTypes.VECTOR_PROTECTED_HEALTH.get();
        var current = entity.getExistingDataOrNull(type);
        if (current != null ? Float.compare(current, health) == 0 : health < 0) return;
        entity.setData(type, health);
    }

    private static Entry ensure(LivingEntity entity, float observedHealth) {
        synchronized (ENTRIES) {
            var existing = ENTRIES.get(entity);
            if (existing != null) return existing;
            reportGetterOverride(entity.getClass());
            var created = new Entry(ProtectedHealthCache.reconcile(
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

    private static Entry find(LivingEntity entity) {
        return entity instanceof Access access ? access.academy$getVectorHealth() : null;
    }

    private static void remove(LivingEntity entity) {
        ENTRIES.remove(entity);
        ((Access) entity).academy$setVectorHealth(null);
    }

    private static boolean isSkillWriter() {
        var caller = CallerAuthority.after(VectorHealthLedger.class, "writeAuthorized");
        return caller.isAcademy() && !caller.merged()
                && (caller.isOriginalClass(VectorReflection.Server.class)
                || caller.declaringClass().getName().equals("org.academy.internal.client.ability.VectorReflectionClientRuntime"));
    }

    public interface Access {
        Entry academy$getVectorHealth();
        void academy$setVectorHealth(Entry entry);
    }

    public static final class Entry {
        private volatile long packed;
        private volatile boolean reflection;
        private volatile int guards;

        private Entry(long packed) {
            this.packed = packed;
        }
    }
}
