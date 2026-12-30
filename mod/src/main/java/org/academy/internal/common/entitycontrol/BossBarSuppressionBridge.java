package org.academy.internal.common.entitycontrol;

import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.server.entity.VitalSuppressionService;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Links {@link ServerBossEvent} instances (including third-party subclasses) declared on
 * {@link LivingEntity} hierarchies to their owning entity so that {@link VitalSuppressionService}
 * projections and authoritative health writes stay synchronized with BossBars even when the
 * entity overrides {@code getHealth()} without delegating to {@code super.getHealth()}.
 */
public final class BossBarSuppressionBridge {
    private static final Map<ServerBossEvent, LivingEntity> OWNERS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final ClassValue<List<Field>> BOSS_BAR_FIELDS = new ClassValue<>() {
        @Override
        protected List<Field> computeValue(Class<?> type) {
            List<Field> fields = new ArrayList<>();
            for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) continue;
                    if (ServerBossEvent.class.isAssignableFrom(f.getType())) {
                        try {
                            if (f.trySetAccessible()) fields.add(f);
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
            return List.copyOf(fields);
        }
    };

    private BossBarSuppressionBridge() {}

    public static void bindEntity(LivingEntity entity) {
        if (entity == null || entity.level().isClientSide()) return;
        List<Field> fields = BOSS_BAR_FIELDS.get(entity.getClass());
        if (fields.isEmpty()) return;
        for (Field f : fields) {
            try {
                if (f.get(entity) instanceof ServerBossEvent bar) {
                    OWNERS.put(bar, entity);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    public static void syncBossBars(LivingEntity entity) {
        if (entity == null || entity.level().isClientSide()) return;
        List<Field> fields = BOSS_BAR_FIELDS.get(entity.getClass());
        if (fields.isEmpty()) return;
        float max = EntityControlApi.getTrueMaxHealth(entity);
        if (!Float.isFinite(max) || !(max > 0.0f)) return;
        float effective = EntityControlApi.getTrueHealth(entity);
        if (!Float.isFinite(effective)) return;
        float progress = Mth.clamp(effective / max, 0.0f, 1.0f);
        for (Field f : fields) {
            try {
                if (f.get(entity) instanceof ServerBossEvent bar) {
                    OWNERS.put(bar, entity);
                    bar.setProgress(progress);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    public static float clampProgress(ServerBossEvent bar, float progress) {
        if (bar == null || !Float.isFinite(progress)) return progress;
        LivingEntity owner = OWNERS.get(bar);
        if (owner == null || owner.level().isClientSide()) return progress;
        if (!VitalSuppressionService.isSuppressed(owner) && !TrueHealthOffsetRuntime.overridesHealth(owner)) {
            return progress;
        }
        float max = EntityControlApi.getTrueMaxHealth(owner);
        if (!Float.isFinite(max) || !(max > 0.0f)) return progress;
        float effective = EntityControlApi.getTrueHealth(owner);
        if (!Float.isFinite(effective)) return progress;
        float capped = Mth.clamp(effective / max, 0.0f, 1.0f);
        return Math.min(progress, capped);
    }
}
