package org.academy.addon.registry;

import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.academy.addon.common.darkmatter.DarkmatterBlockProfile;
import org.academy.addon.common.darkmatter.DarkmatterIntegrity;
import org.academy.addon.common.darkmatter.DarkmatterShapingProfile;

import static org.academy.AcademyCraft.MOD_ID;

public final class AddonItemDataComponents {
    public static final DeferredRegister.DataComponents DATA_COMPONENTS =
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, MOD_ID);

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<DarkmatterIntegrity>>
            DARKMATTER_INTEGRITY = DATA_COMPONENTS.registerComponentType(
            "darkmatter_integrity", builder -> builder
                    .persistent(DarkmatterIntegrity.CODEC)
                    .networkSynchronized(DarkmatterIntegrity.STREAM_CODEC));

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<DarkmatterShapingProfile>>
            DARKMATTER_SHAPING_PROFILE = DATA_COMPONENTS.registerComponentType(
            "darkmatter_shaping_profile", builder -> builder
                    .persistent(DarkmatterShapingProfile.CODEC)
                    .networkSynchronized(DarkmatterShapingProfile.STREAM_CODEC));

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<DarkmatterShapingProfile>>
            DARKMATTER_COATING_PROFILE = DATA_COMPONENTS.registerComponentType(
            "darkmatter_coating_profile", builder -> builder
                    .persistent(DarkmatterShapingProfile.CODEC)
                    .networkSynchronized(DarkmatterShapingProfile.STREAM_CODEC));

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<DarkmatterBlockProfile>>
            DARKMATTER_BLOCK_PROFILE = DATA_COMPONENTS.registerComponentType(
            "darkmatter_block_profile", builder -> builder
                    .persistent(DarkmatterBlockProfile.CODEC)
                    .networkSynchronized(DarkmatterBlockProfile.STREAM_CODEC));

    private AddonItemDataComponents() {
    }
}
