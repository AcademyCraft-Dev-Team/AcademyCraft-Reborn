package org.academy.internal.server.time;

import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.ClientboundRemoveMobEffectPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.common.CommonHooks;
import org.academy.api.server.ability.VectorDefenseProtection;
import org.academy.mixin.common.TemporalEffectAccess;
import org.academy.mixin.common.TemporalHiddenEffectAccess;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Reconciles ongoing effects without performing a new application, effect tick or advancement trigger. */
record TemporalStatusFrame(Map<Holder<MobEffect>, Layer> values) {
    private static final int MAX_LAYERS = 32;
    private static final TemporalStatusFrame EMPTY = new TemporalStatusFrame(Map.of());
    // Instant effects, raid/omen logic, death-triggered effects and modded lifecycles cannot be replayed locally.
    private static final Set<Holder<MobEffect>> SUPPORTED = Set.of(
            MobEffects.SPEED, MobEffects.SLOWNESS, MobEffects.HASTE, MobEffects.MINING_FATIGUE, MobEffects.STRENGTH,
            MobEffects.JUMP_BOOST, MobEffects.NAUSEA, MobEffects.REGENERATION, MobEffects.RESISTANCE,
            MobEffects.FIRE_RESISTANCE, MobEffects.WATER_BREATHING, MobEffects.INVISIBILITY, MobEffects.BLINDNESS,
            MobEffects.NIGHT_VISION, MobEffects.HUNGER, MobEffects.WEAKNESS, MobEffects.POISON, MobEffects.WITHER,
            MobEffects.HEALTH_BOOST, MobEffects.ABSORPTION, MobEffects.GLOWING, MobEffects.LUCK, MobEffects.UNLUCK,
            MobEffects.SLOW_FALLING, MobEffects.CONDUIT_POWER, MobEffects.DOLPHINS_GRACE, MobEffects.DARKNESS,
            MobEffects.BREATH_OF_THE_NAUTILUS);

    static boolean supportsDeath(LivingEntity actor) {
        return SUPPORTED.containsAll(actor.getActiveEffectsMap().keySet());
    }

    static @Nullable TemporalStatusFrame capture(LivingEntity entity, @Nullable TemporalStatusFrame previous) {
        if (entity.getActiveEffects().isEmpty()) return EMPTY;
        var result = new HashMap<Holder<MobEffect>, Layer>();
        int remaining = MAX_LAYERS;
        for (var effect : entity.getActiveEffects()) {
            if (!SUPPORTED.contains(effect.getEffect())) continue;
            for (var stage = effect; stage != null; stage = hidden(stage)) {
                if (--remaining < 0) return null;
            }
            result.put(effect.getEffect(), Layer.capture(effect));
        }
        if (result.isEmpty()) return EMPTY;
        if (previous != null && result.equals(previous.values)) return previous;
        return new TemporalStatusFrame(Map.copyOf(result));
    }

    boolean restore(LivingEntity entity) {
        var active = entity.getActiveEffectsMap();
        if (active.isEmpty() && values.isEmpty()) return true;
        boolean changed = false;
        boolean restored = true;
        for (var type : List.copyOf(active.keySet())) {
            if (!SUPPORTED.contains(type) || values.containsKey(type)) continue;
            active.remove(type);
            type.value().removeAttributeModifiers(entity.getAttributes());
            if (entity instanceof ServerPlayer player && player.connection != null) {
                player.connection.send(new ClientboundRemoveMobEffectPacket(entity.getId(), type));
            }
            changed = true;
        }
        for (var entry : values.entrySet()) {
            var type = entry.getKey();
            var before = active.get(type);
            var snapshot = entry.getValue();
            if (snapshot.matches(before)) continue;
            var replacement = snapshot.create(type);
            if (VectorDefenseProtection.blocksEffect(entity, replacement)
                    || !CommonHooks.canMobEffectBeApplied(entity, replacement, null)) {
                restored = false;
                continue;
            }
            if (before == null || before.getAmplifier() != replacement.getAmplifier()) {
                type.value().addAttributeModifiers(entity.getAttributes(), replacement.getAmplifier());
            }
            if (before != null) replacement.copyBlendState(before);
            active.put(type, replacement);
            if (entity instanceof ServerPlayer player && player.connection != null) {
                player.connection.send(new ClientboundUpdateMobEffectPacket(entity.getId(), replacement, before == null));
            }
            changed |= before == null || before.isAmbient() != replacement.isAmbient()
                    || before.isVisible() != replacement.isVisible();
        }
        if (changed) {
            var access = (TemporalEffectAccess) entity;
            access.academy$markReplayedEffectsDirty();
            access.academy$syncReplayedEffects();
        }
        return restored;
    }

    private static @Nullable MobEffectInstance hidden(MobEffectInstance instance) {
        return ((TemporalHiddenEffectAccess) instance).academy$hiddenEffect();
    }

    private record Layer(int duration, int amplifier, boolean ambient, boolean visible, boolean icon,
                         @Nullable Layer next) {
        static Layer capture(MobEffectInstance effect) {
            var hidden = hidden(effect);
            return new Layer(effect.getDuration(), effect.getAmplifier(), effect.isAmbient(), effect.isVisible(),
                    effect.showIcon(), hidden == null ? null : capture(hidden));
        }

        boolean matches(@Nullable MobEffectInstance effect) {
            return effect != null && duration == effect.getDuration() && amplifier == effect.getAmplifier()
                    && ambient == effect.isAmbient() && visible == effect.isVisible() && icon == effect.showIcon()
                    && (next == null ? hidden(effect) == null : next.matches(hidden(effect)));
        }

        MobEffectInstance create(Holder<MobEffect> type) {
            return new MobEffectInstance(type, duration, amplifier, ambient, visible, icon,
                    next == null ? null : next.create(type));
        }
    }
}
