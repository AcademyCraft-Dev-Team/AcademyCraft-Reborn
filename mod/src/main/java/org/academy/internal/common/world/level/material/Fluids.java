package org.academy.internal.common.world.level.material;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import static org.academy.AcademyCraft.MOD_ID;
import static org.academy.AcademyCraft.academy;

public final class Fluids {
    public static final DeferredRegister<Fluid> FLUIDS = DeferredRegister.create(Registries.FLUID, MOD_ID);
    public static final DeferredHolder<Fluid, ImagPhaseFluid> IMAG_PHASE =
            FLUIDS.register("imag_phase", ImagPhaseFluid::new);

    static {
        FLUIDS.addAlias(academy("flowing_imag_phase"), IMAG_PHASE.getId());
    }

    private Fluids() {
    }
}
