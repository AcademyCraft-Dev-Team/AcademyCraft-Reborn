package org.academy.internal.common.entitycontrol;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.entity.SurvivalDefense;
import org.academy.api.server.entity.VitalSuppressionService;
import org.academy.internal.common.ability.accelerator.skills.lv3.VectorDeviation;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.ability.teleport.skills.lv5.Flashing;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/** Server-owned, instance-scoped projection. Reconciliation never publishes damage callbacks. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class TrueHealthOffsetRuntime {
    private static final String SAVE_KEY = "academy_true_health_offset";
    private static final Set<LivingEntity> ACTIVE = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final ClassValue<Boolean> BASE_HEALTH_READER = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            try {
                return type.getMethod("getHealth").getDeclaringClass() == LivingEntity.class;
            } catch (ReflectiveOperationException ignored) {
                return false;
            }
        }
    };

    private TrueHealthOffsetRuntime() {}

    public static float effectiveHealth(LivingEntity entity) {
        if (!VitalSuppressionService.isRawRead(entity)) {
            if (org.academy.internal.server.entity.EntityDeathRuntime.isLethal(entity)) return 0;
            float protectedHealth = VitalSuppressionService.protectedHealth(entity);
            if (!Float.isNaN(protectedHealth)) return protectedHealth;
        }
        if (org.academy.internal.common.world.entity.misaka.protection.MisakaVitalState.protects(entity)) {
            return projectHealth(entity, org.academy.internal.common.world.entity.misaka.protection.MisakaVitalState.health(entity, 1.0f));
        }
        float raw = EntityControlApi.getAuthoritativeHealth(entity);
        if (VitalSuppressionService.isRawRead(entity)) return raw;
        // A detached display getter is not a second, unbounded combat pool.
        if (overridesHealth(entity) && "vanilla".equals(EntityControlApi.describeTrueHealthLocator(entity))) {
            float maximum = EntityControlApi.getTrueMaxHealth(entity);
            if (Float.isFinite(maximum) && maximum > 0 && raw > maximum) raw = maximum;
        }
        return projectHealth(entity, applyStoredOffset(entity, raw));
    }

    /** Applies the current instance offset to a finite value read from its authoritative storage. */
    public static float applyStoredOffset(LivingEntity entity, float observed) {
        var state = ((HealthOffsetAccess) entity).academy$getHealthOffset();
        if (state == null) return observed;
        double offset = Double.longBitsToDouble(state.encodedOffset ^ state.mask);
        if (!Double.isFinite(offset) || offset < 0) return observed;
        return Math.min(observed, (float) Math.max(0, state.maximum - offset));
    }

    private static float projectHealth(LivingEntity entity, float observed) {
        var projected = VitalSuppressionService.projectedHealth(entity, observed);
        return Float.isFinite(projected) ? projected : observed;
    }

    public static boolean overridesHealth(LivingEntity entity) {
        return !BASE_HEALTH_READER.get(entity.getClass());
    }

    /** Only the base reader can guarantee that direct getHealth calls see the ceiling. */
    public static boolean supports(LivingEntity entity) {
        if (org.academy.internal.common.world.entity.misaka.protection.MisakaVitalState.protects(entity)) return false;
        return entity instanceof HealthOffsetAccess && !overridesHealth(entity)
                && EntityControlApi.describeTrueHealthLocator(entity).equals("vanilla");
    }

    public static boolean permits(LivingEntity entity, float expected) {
        if (org.academy.internal.common.world.entity.misaka.protection.MisakaVitalState.protects(entity)) {
            return Float.isFinite(expected) && expected >= 0.0f;
        }
        if (SurvivalDefense.applyHealthReadGuard(entity, expected) > expected + 0.0001f) return false;
        if (org.academy.internal.common.ability.accelerator.reflection.ActorVectorReflection.active(entity)) return false;
        if (entity instanceof ServerPlayer player) {
            if (VectorReflection.Server.usesFullInstanceProtection(player)
                    || Flashing.Server.blocksNegativeHealthWrite(player, expected)) return false;
            if (VectorDeviation.Server.limitHealthWrite(player,
                    EntityControlApi.getAuthoritativeHealth(player), expected) > expected + 0.0001f) return false;
        }
        return true;
    }

    /** Called once per accepted true hit, never by maintenance or ordinary damage. */
    public static boolean install(LivingEntity entity, float expected) {
        return supports(entity) && install(entity, expected, false);
    }

    /** An overriding reader need not expose the server's committed combat health. */
    public static boolean installIntent(LivingEntity entity, float expected) {
        return overridesHealth(entity) && entity instanceof HealthOffsetAccess
                && !org.academy.internal.common.world.entity.misaka.protection.MisakaVitalState.protects(entity)
                && install(entity, expected, true);
    }

    private static boolean install(LivingEntity entity, float expected, boolean useCombatReader) {
        if (!(entity.level() instanceof ServerLevel)
                || !Float.isFinite(expected) || expected < 0 || !permits(entity, expected)) return false;
        double maximum = EntityControlApi.getTrueMaxHealth(entity);
        if (!Double.isFinite(maximum) || maximum <= 0 || expected > maximum) return false;
        var access = (HealthOffsetAccess) entity;
        var previous = access.academy$getHealthOffset();
        var state = new HealthOffsetState(maximum, expected, entity.level().getGameTime());
        access.academy$setHealthOffset(state);
        float observed = useCombatReader ? effectiveHealth(entity) : entity.getHealth();
        if (!Float.isFinite(observed) || Math.abs(observed - expected) > 0.05f) {
            access.academy$setHealthOffset(previous);
            return false;
        }
        ACTIVE.add(entity);
        persistAndSync(entity);
        return true;
    }

    public static void clear(LivingEntity entity) {
        ((HealthOffsetAccess) entity).academy$setHealthOffset(null);
        ACTIVE.remove(entity);
        entity.getPersistentData().remove(SAVE_KEY);
        ((HealthOffsetAccess) entity).academy$syncHealthOffset(-1);
    }

    public static void commitDeath(LivingEntity entity) {
        if (org.academy.internal.common.world.entity.misaka.protection.MisakaVitalState.protects(entity)) return;
        var state = ((HealthOffsetAccess) entity).academy$getHealthOffset();
        if (state == null) return;
        state.dead = true;
        state.encodedOffset = Double.doubleToRawLongBits(state.maximum) ^ state.mask;
        persistAndSync(entity);
    }

    /** Called after normal damage: retain the already committed loss without refreshing timeout. */
    public static void afterOrdinaryDamage(LivingEntity entity) {
        if (org.academy.internal.common.world.entity.misaka.protection.MisakaVitalState.protects(entity)) return;
        var state = ((HealthOffsetAccess) entity).academy$getHealthOffset();
        if (state == null || state.dead
                || org.academy.internal.common.world.damagesource.TrueDamageCompatibility.isHurtNotification(entity)) return;
        double offset = Double.longBitsToDouble(state.encodedOffset ^ state.mask);
        float observed = entity.getHealth();
        if (Double.isFinite(offset) && Float.isFinite(observed)) {
            state.encodedOffset = Double.doubleToRawLongBits(Math.max(offset, state.maximum - observed)) ^ state.mask;
            persistAndSync(entity);
        }
    }

    public static void persistAndSync(LivingEntity entity) {
        if (!(entity.level() instanceof ServerLevel)) return;
        var state = ((HealthOffsetAccess) entity).academy$getHealthOffset();
        if (state == null) return;
        double offset = Double.longBitsToDouble(state.encodedOffset ^ state.mask);
        if (!Double.isFinite(offset) || offset < 0) { clear(entity); return; }
        var tag = new CompoundTag();
        tag.putLong("value", state.encodedOffset);
        tag.putLong("mask", state.mask);
        tag.putDouble("maximum", state.maximum);
        tag.putLong("hit", state.lastHit);
        tag.putLong("advanced", state.advancedAt);
        tag.putBoolean("dead", state.dead);
        entity.getPersistentData().put(SAVE_KEY, tag);
        ((HealthOffsetAccess) entity).academy$syncHealthOffset((float) Math.max(0, state.maximum - offset));
    }

    private static void reconcile(LivingEntity entity) {
        if (org.academy.internal.common.world.entity.misaka.protection.MisakaVitalState.protects(entity)) {
            clear(entity);
            return;
        }
        if (entity.isRemoved()) { ACTIVE.remove(entity); return; }
        var state = ((HealthOffsetAccess) entity).academy$getHealthOffset();
        if (state == null) { ACTIVE.remove(entity); return; }
        if (((org.academy.mixin.common.LivingEntityDamageInvoker) entity).academy$isDead()) {
            state.dead = true;
            state.encodedOffset = Double.doubleToRawLongBits(state.maximum) ^ state.mask;
        }
        state.advance(entity.level().getGameTime(), EntityControlApi.getTrueMaxHealth(entity));
        double offset = Double.longBitsToDouble(state.encodedOffset ^ state.mask);
        if (!state.dead && offset <= 0) { clear(entity); return; }
        float ceiling = (float) Math.max(0, state.maximum - offset);
        if (EntityControlApi.getAuthoritativeHealth(entity) > ceiling && needsPhysicalClamp(entity, ceiling)) {
            org.academy.api.server.damage.HealthLossGuards.maintenance(entity,
                    () -> EntityControlApi.forceSetTrueHealth(entity, ceiling));
        }
        persistAndSync(entity);
    }

    private static boolean needsPhysicalClamp(LivingEntity entity, float ceiling) {
        if (!overridesHealth(entity) || !"vanilla".equals(EntityControlApi.describeTrueHealthLocator(entity))) return true;
        // The getter can still say "full" after setHealth succeeded. Decay must never refill that slot.
        return entity.getEntityData().get(org.academy.mixin.common.LivingHealthDataAccessor.academy$healthAccessor()) > ceiling;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void afterEntityTick(EntityTickEvent.Post event) {
        if (event.getEntity() instanceof LivingEntity living && living.level() instanceof ServerLevel
                && ((HealthOffsetAccess) living).academy$getHealthOffset() != null) reconcile(living);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void afterServerTick(ServerTickEvent.Post event) {
        // Also advances paused entities; multiple logical entity ticks cannot accelerate decay.
        for (var entity : ACTIVE.toArray(LivingEntity[]::new)) reconcile(entity);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void join(EntityJoinLevelEvent event) {
        if (event.isCanceled() || !(event.getLevel() instanceof ServerLevel)
                || !(event.getEntity() instanceof LivingEntity entity)) return;
        var saved = entity.getPersistentData().getCompound(SAVE_KEY).orElse(null);
        if (saved == null || org.academy.internal.common.world.entity.misaka.protection.MisakaVitalState.protects(entity)
                || !overridesHealth(entity) && !supports(entity)) return;
        double maximum = saved.getDoubleOr("maximum", Double.NaN);
        double offset = Double.longBitsToDouble(saved.getLongOr("value", 0) ^ saved.getLongOr("mask", 0));
        long now = entity.level().getGameTime();
        long hit = saved.getLongOr("hit", now - 400);
        if (!Double.isFinite(maximum) || maximum <= 0 || !Double.isFinite(offset)
                || offset < 0 || offset > maximum || hit > now) { clear(entity); return; }
        var state = new HealthOffsetState(maximum, maximum - offset, hit);
        state.advancedAt = Math.clamp(saved.getLongOr("advanced", hit), hit, now);
        state.dead = saved.getBooleanOr("dead", false);
        ((HealthOffsetAccess) entity).academy$setHealthOffset(state);
        ACTIVE.add(entity);
        reconcile(entity);
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof LivingEntity entity && event.getLevel() instanceof ServerLevel) {
            persistAndSync(entity);
            ACTIVE.remove(entity);
        }
    }

    @SubscribeEvent
    public static void clonePlayer(PlayerEvent.Clone event) {
        if (event.isWasDeath()) clear(event.getEntity());
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) { ACTIVE.clear(); }
}
