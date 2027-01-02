package org.academy.internal.common.world.effect;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import static org.academy.AcademyCraft.MOD_ID;

public final class StatusEffects {
    public static final DeferredRegister<MobEffect> MOB_EFFECTS =
            DeferredRegister.create(BuiltInRegistries.MOB_EFFECT, MOD_ID);

    public static final DeferredHolder<MobEffect, MobEffect> IMPRISONED =
            MOB_EFFECTS.register("imprisoned", ImprisonedEffect::new);
    public static final DeferredHolder<MobEffect, AnimationSignal> CAST_ANIMATION =
            MOB_EFFECTS.register("cast_animation", AnimationSignal::new);
    public static final DeferredHolder<MobEffect, AnimationSignal> FLIGHT_ANIMATION =
            MOB_EFFECTS.register("flight_animation", AnimationSignal::new);

    private StatusEffects() {
    }

    public static final class AnimationSignal extends MobEffect {
        private AnimationSignal() {
            super(MobEffectCategory.NEUTRAL, 0);
        }
    }

    private static final class ImprisonedEffect extends MobEffect {
        private ImprisonedEffect() {
            super(MobEffectCategory.HARMFUL, 0x76678F);
        }
    }
}
