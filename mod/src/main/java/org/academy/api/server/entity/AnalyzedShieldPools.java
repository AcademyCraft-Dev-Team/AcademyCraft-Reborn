package org.academy.api.server.entity;

import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.entity.PartEntity;
import org.academy.AcademyCraft;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public final class AnalyzedShieldPools {
    public static final Identifier POOL = AcademyCraft.academy("analyzed_entity_shield");
    public static final ShieldPoolAdapter ADAPTER = new ShieldPoolAdapter() {
        @Override
        public Identifier id() {
            return POOL;
        }

        @Override
        public boolean supports(Entity subject) {
            return accessor(canonicalSubject(subject)).isPresent();
        }

        @Override
        public Entity canonicalSubject(Entity subject) {
            return subject instanceof PartEntity<?> part ? part.getParent() : subject;
        }

        @Override
        public float current(Entity subject) {
            var root = canonicalSubject(subject);
            return Math.max(0, root.getEntityData().get(accessor(root).orElseThrow()));
        }

        @Override
        public void writeCurrent(Entity subject, float amount) {
            var root = canonicalSubject(subject);
            root.getEntityData().set(accessor(root).orElseThrow(), amount);
        }

        @Override
        public void setCeiling(Entity subject, float ceiling) {

        }
    };
    private static final Map<Class<?>, EntityDataAccessor<Float>> STORAGE = new ConcurrentHashMap<>();

    private AnalyzedShieldPools() {
    }

    public static void register(Class<? extends Entity> owner, EntityDataAccessor<Float> accessor) {
        if (accessor.serializer() != EntityDataSerializers.FLOAT || LivingEntity.class.isAssignableFrom(owner))
            throw new IllegalArgumentException("Expected a non-living float shield");
        STORAGE.putIfAbsent(owner, accessor);
    }

    public static Optional<EntityDataAccessor<Float>> accessor(@Nullable Entity subject) {
        return subject == null || subject instanceof LivingEntity ? Optional.empty() : Optional.ofNullable(STORAGE.get(subject.getClass()));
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

}
