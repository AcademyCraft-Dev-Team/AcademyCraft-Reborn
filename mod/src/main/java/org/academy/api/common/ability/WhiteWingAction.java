package org.academy.api.common.ability;

import net.minecraft.resources.ResourceLocation;
import org.academy.AcademyCraft;
import org.jspecify.annotations.Nullable;

public enum WhiteWingAction {
    SWEEP("wing_sweep", 30, 20), DASH("wing_dash", 60, 80), GUARD("guard_entity", 40, 0);

    private final ResourceLocation id;
    public final double cost;
    public final int cooldown;

    WhiteWingAction(String name, double cost, int cooldown) {
        id = AcademyCraft.academy(name);
        this.cost = cost;
        this.cooldown = cooldown;
    }

    public ResourceLocation id() { return id; }

    public static @Nullable WhiteWingAction fromId(ResourceLocation id) {
        for (var action : values()) if (action.id.equals(id)) return action;
        return null;
    }
}
