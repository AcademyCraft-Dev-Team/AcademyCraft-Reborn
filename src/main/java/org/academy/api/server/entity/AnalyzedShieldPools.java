package org.academy.api.server.entity;

import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.entity.PartEntity;
import org.academy.AcademyCraft;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** Shared discovery of synchronized shield storage for non-living entities and multipart roots. */
public final class AnalyzedShieldPools {
    public static final Identifier POOL = AcademyCraft.academy("analyzed_entity_shield");
    public static final ShieldPoolAdapter ADAPTER = new ShieldPoolAdapter() {
        @Override public Identifier id() { return POOL; }
        @Override public boolean supports(Entity subject) { return accessor(canonicalSubject(subject)).isPresent(); }
        @Override public Entity canonicalSubject(Entity subject) {
            return subject instanceof PartEntity<?> part ? part.getParent() : subject;
        }
        @Override public float current(Entity subject) {
            var root = canonicalSubject(subject);
            return Math.max(0, root.getEntityData().get(accessor(root).orElseThrow()));
        }
        @Override public void writeCurrent(Entity subject, float amount) {
            var root = canonicalSubject(subject);
            root.getEntityData().set(accessor(root).orElseThrow(), amount);
        }
        @Override public void setCeiling(Entity subject, float ceiling) {
            // Common synchronized-data hooks apply the service's current ceiling to this storage.
        }
    };
    private static final ClassValue<Optional<EntityDataAccessor<Float>>> STORAGE = new ClassValue<>() {
        @Override protected Optional<EntityDataAccessor<Float>> computeValue(Class<?> type) { return discover(type); }
    };

    private AnalyzedShieldPools() {}

    public static Optional<EntityDataAccessor<Float>> accessor(@Nullable Entity subject) {
        return subject == null || subject instanceof LivingEntity ? Optional.empty() : STORAGE.get(subject.getClass());
    }

    public static float clampWrite(Entity subject, float requested) {
        if (subject.level().isClientSide()) return requested;
        float ceiling = ShieldSuppressionService.projected(subject, POOL, Float.NaN);
        return Float.isFinite(ceiling) ? Float.isFinite(requested) ? Math.clamp(requested, 0, ceiling) : ceiling : requested;
    }

    public static Object projectRead(Entity subject, EntityDataAccessor<?> accessor, Object observed) {
        if (!(observed instanceof Float stored) || subject.level().isClientSide()
                || accessor(subject).filter(found -> found.id() == accessor.id()).isEmpty()) return observed;
        float projected = ShieldSuppressionService.projected(subject, POOL, stored);
        return Float.isFinite(projected) ? projected : observed;
    }

    @SuppressWarnings("unchecked")
    private static Optional<EntityDataAccessor<Float>> discover(Class<?> actualType) {
        if (!Entity.class.isAssignableFrom(actualType) || LivingEntity.class.isAssignableFrom(actualType)) return Optional.empty();
        var hierarchy = new LinkedHashMap<String, byte[]>();
        try {
            for (var type = actualType; type != null && type != Entity.class; type = type.getSuperclass()) {
                String resource = "/" + type.getName().replace('.', '/') + ".class";
                try (var stream = type.getResourceAsStream(resource)) {
                    if (stream == null) return Optional.empty();
                    hierarchy.put(type.getName(), stream.readAllBytes());
                }
            }
            var analyzer = Class.forName("org.academy.internal.coremod.transform.SyncedShieldAnalysis");
            var match = (Map<String, String>) analyzer.getMethod("findStorage", Map.class).invoke(null, hierarchy);
            if (match.isEmpty()) return Optional.empty();
            var owner = Class.forName(match.get("owner"), false, actualType.getClassLoader());
            var field = owner.getDeclaredField(match.get("field"));
            if (!field.trySetAccessible() || !(field.get(null) instanceof EntityDataAccessor<?> accessor)
                    || accessor.serializer() != EntityDataSerializers.FLOAT) return Optional.empty();
            return Optional.of((EntityDataAccessor<Float>) accessor);
        } catch (ReflectiveOperationException | IOException | LinkageError failure) {
            var cause = failure instanceof InvocationTargetException invocation ? invocation.getCause() : failure;
            AcademyCraft.LOGGER.debug("Could not prove synchronized shield storage for {}", actualType.getName(), cause);
            return Optional.empty();
        }
    }
}
