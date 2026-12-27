package org.academy.api.common.ability.program.registry;

import net.minecraft.resources.ResourceLocation;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.ProgramSpatialLimits;
import org.academy.api.common.ability.AbilityCategoryNames;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

public final class AbilityProgramSpatialRanges {
    private static final Map<ResourceLocation, ProgramSpatialLimits> RANGES = new ConcurrentHashMap<>(Map.of(
            AcademyCraft.academy(AbilityCategoryNames.TELEPORT), ProgramSpatialLimits.uniform(64.0),
            AcademyCraft.academy(AbilityCategoryNames.ELECTROMASTER), ProgramSpatialLimits.uniform(48.0),
            AcademyCraft.academy(AbilityCategoryNames.MELTDOWNER), ProgramSpatialLimits.uniform(32.0),
            AcademyCraft.academy(AbilityCategoryNames.AEROMANIP), ProgramSpatialLimits.uniform(32.0),
            AcademyCraft.academy(AbilityCategoryNames.ACCELERATOR), ProgramSpatialLimits.uniform(24.0)
    ));

    private AbilityProgramSpatialRanges() {
    }

    public static void register(ResourceLocation category, ProgramSpatialLimits limits) {
        RANGES.put(Objects.requireNonNull(category, "category"), Objects.requireNonNull(limits, "limits"));
    }

    public static ProgramSpatialLimits forCategory(ResourceLocation category) {
        Objects.requireNonNull(category, "category");
        return RANGES.getOrDefault(category, ProgramSpatialLimits.DEFAULT);
    }
}
