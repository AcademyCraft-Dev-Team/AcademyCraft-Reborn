package org.academy.addon.registry;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.academy.AcademyCraft;

public final class AddonSoundEvents {
    public static final DeferredRegister<SoundEvent> SOUND_EVENTS = DeferredRegister.create(BuiltInRegistries.SOUND_EVENT, AcademyCraft.MOD_ID);
    public static final DeferredHolder<SoundEvent, SoundEvent> MENTAL_INTRUSION = register("mental_intrusion");
    public static final DeferredHolder<SoundEvent, SoundEvent> SENSORY_DISTORTION = register("sensory_distortion");
    public static final DeferredHolder<SoundEvent, SoundEvent> PRECISION_OPERATION = register("precision_operation");
    public static final DeferredHolder<SoundEvent, SoundEvent> MENTAL_REMOTE_CLICK = register("mental_remote_click");
    public static final DeferredHolder<SoundEvent, SoundEvent> MENTAL_PAIN_BLOCK = register("mental_pain_block");
    public static final DeferredHolder<SoundEvent, SoundEvent> MENTAL_MIND_DESTRUCTION = register("mental_mind_destruction");
    public static final DeferredHolder<SoundEvent, SoundEvent> DARKMATTER_GENERATE = register("darkmatter_generate");
    public static final DeferredHolder<SoundEvent, SoundEvent> DARKMATTER_PHASE_TUNE = register("darkmatter_phase_tune");
    public static final DeferredHolder<SoundEvent, SoundEvent> DARKMATTER_DISASSEMBLE = register("darkmatter_disassemble");
    public static final DeferredHolder<SoundEvent, SoundEvent> DARKMATTER_CUT = register("darkmatter_cut");
    public static final DeferredHolder<SoundEvent, SoundEvent> DARKMATTER_WINGS = register("darkmatter_wings");

    private AddonSoundEvents() {
    }

    private static DeferredHolder<SoundEvent, SoundEvent> register(String name) {
        return SOUND_EVENTS.register(name, () -> SoundEvent.createVariableRangeEvent(AcademyCraft.academy(name)));
    }
}
