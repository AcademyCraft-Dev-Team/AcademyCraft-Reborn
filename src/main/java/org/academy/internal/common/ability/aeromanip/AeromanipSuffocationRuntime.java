package org.academy.internal.common.ability.aeromanip;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.damage.AsphyxiationDamageSource;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.server.ability.CoordinatedEmpowermentQuery;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.aeromanip.skills.lv2.BreathingBubble;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Custom Aeromanip suffocation buildup (0-1000) shared by Vacuum Domain, Turbulent Cavitation,
 * and active Aeromanip skills. Replaces vanilla drowning-bar coupling.
 */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class AeromanipSuffocationRuntime {
    public static final float MAX_VALUE = 1000.0f;
    public static final float COORDINATED_ASPHYXIATION_THRESHOLD = 800.0f;
    public static final long RETENTION_TICKS = 200L;
    public static final float DECAY_PER_TICK = 12.5f;

    public static final float CAVITATION_INITIAL_DELTA = 40.0f;
    public static final float VACUUM_PULSE_DELTA = 10.0f;
    public static final float VACUUM_MILESTONE_PULSE_DELTA = 12.0f;
    public static final float ACTIVE_SKILL_DEFAULT_DELTA = 65.0f;

    private static final Map<UUID, State> STATES = new HashMap<>();

    private AeromanipSuffocationRuntime() {
    }

    public static float apply(@Nullable ServerPlayer owner, @Nullable LivingEntity target, float delta) {
        if (target == null || !target.isAlive() || target.isRemoved()
                || !(target.level() instanceof ServerLevel level)
                || !Float.isFinite(delta) || delta <= 0.0f) {
            return 0.0f;
        }
        if (owner != null && CoordinatedEmpowermentQuery.isCoordinatedAlly(owner, target)) {
            return 0.0f;
        }
        if (BreathingBubble.Server.protects(target)) {
            STATES.remove(target.getUUID());
            return 0.0f;
        }
        float effectiveDelta = owner != null && CoordinatedEmpowermentQuery.isCoordinated(owner)
                ? delta * 2.0f
                : delta;
        long now = level.getServer().getTickCount();
        var state = STATES.get(target.getUUID());
        if (state == null || !state.dimension.equals(level.dimension())) {
            state = new State(level.dimension(), owner == null ? null : owner.getUUID(), now);
            STATES.put(target.getUUID(), state);
        } else if (owner != null) {
            state.ownerId = owner.getUUID();
        }
        state.value = Math.min(MAX_VALUE, state.value + effectiveDelta);
        state.lastAppliedTick = now;
        return state.value;
    }

    public static float value(@Nullable LivingEntity target) {
        if (target == null || !(target.level() instanceof ServerLevel level)) return 0.0f;
        var state = STATES.get(target.getUUID());
        if (state == null || !state.dimension.equals(level.dimension())) return 0.0f;
        return state.value;
    }

    public static void clear(@Nullable LivingEntity target) {
        if (target != null) STATES.remove(target.getUUID());
    }

    /** Independent multiplier for Aeromanip skill damage: 1.0x at 0, up to 2.0x at 1000. */
    public static float damageMultiplier(@Nullable LivingEntity target) {
        float current = value(target);
        if (current <= 0.0f) return 1.0f;
        return 1.0f + Math.clamp(current / MAX_VALUE, 0.0f, 1.0f);
    }

    public static boolean isAeromanipSkill(@Nullable Skill skill) {
        return skill != null && skill.getCategory() == AbilityCategories.AEROMANIP.get();
    }

    public static boolean shouldConvertToAsphyxiation(@Nullable ServerPlayer owner,
                                                      @Nullable LivingEntity target,
                                                      @Nullable Skill skill) {
        if (!isAeromanipSkill(skill) || target == null) return false;
        if (skill == Skills.TURBULENT_CAVITATION.get()) return false;
        float threshold = owner != null && CoordinatedEmpowermentQuery.isCoordinated(owner)
                ? COORDINATED_ASPHYXIATION_THRESHOLD
                : MAX_VALUE;
        return value(target) >= threshold;
    }

    public static DamageSource transformSourceIfNeeded(@Nullable ServerPlayer owner,
                                                       @Nullable LivingEntity target,
                                                       DamageSource source) {
        if (source instanceof AsphyxiationDamageSource) return source;
        if (source instanceof SkillDamageSource skillSource
                && shouldConvertToAsphyxiation(owner, target, skillSource.getSkill())) {
            return new AsphyxiationDamageSource(skillSource);
        }
        return source;
    }

    public static float scaleAeromanipDamage(@Nullable ServerPlayer owner,
                                             @Nullable LivingEntity target,
                                             @Nullable Skill skill,
                                             float amount) {
        return scaleAeromanipDamage(owner, target, skill, amount, 0.0f);
    }

    public static float scaleAeromanipDamage(@Nullable ServerPlayer owner,
                                             @Nullable LivingEntity target,
                                             @Nullable Skill skill,
                                             float amount,
                                             float maximumHealthPart) {
        if (!isAeromanipSkill(skill) || target == null || !Float.isFinite(amount) || amount <= 0.0f) {
            return amount;
        }
        if (maximumHealthPart >= amount) return amount;
        float scaled = amount * damageMultiplier(target);
        if (owner != null && CoordinatedEmpowermentQuery.isCoordinated(owner)
                && value(target) >= MAX_VALUE
                && skill != Skills.TURBULENT_CAVITATION.get()) {
            scaled *= 1.25f;
        }
        return scaled;
    }

    public static void applyActiveSkillBuildup(@Nullable ServerPlayer owner,
                                               @Nullable LivingEntity target,
                                               @Nullable Skill skill) {
        if (!isAeromanipSkill(skill) || target == null) return;
        if (skill == Skills.TURBULENT_CAVITATION.get() || skill == Skills.VACUUM_DOMAIN.get()) return;
        float delta = skill == Skills.ADIABATIC_COMPRESSION.get() ? 180.0f : ACTIVE_SKILL_DEFAULT_DELTA;
        apply(owner, target, delta);
    }

    public static float cavitationSettlementDelta(float baseDamage) {
        return Math.clamp(25.0f + Math.max(0.0f, baseDamage) * 1.5f, 25.0f, 55.0f);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (STATES.isEmpty()) return;
        var server = event.getServer();
        long now = server.getTickCount();
        var iterator = STATES.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var state = entry.getValue();
            var level = server.getLevel(state.dimension);
            var entity = level == null ? null : level.getEntity(entry.getKey());
            if (!(entity instanceof LivingEntity living) || !living.isAlive() || living.isRemoved()) {
                iterator.remove();
                continue;
            }
            if (BreathingBubble.Server.protects(living)) {
                iterator.remove();
                continue;
            }
            if (now - state.lastAppliedTick > RETENTION_TICKS) {
                state.value = Math.max(0.0f, state.value - DECAY_PER_TICK);
                if (state.value <= 0.0f) {
                    iterator.remove();
                }
            }
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent ignored) {
        STATES.clear();
    }

    private static final class State {
        private final ResourceKey<Level> dimension;
        private @Nullable UUID ownerId;
        private float value;
        private long lastAppliedTick;

        private State(ResourceKey<Level> dimension, @Nullable UUID ownerId, long lastAppliedTick) {
            this.dimension = dimension;
            this.ownerId = ownerId;
            this.lastAppliedTick = lastAppliedTick;
        }
    }
}
