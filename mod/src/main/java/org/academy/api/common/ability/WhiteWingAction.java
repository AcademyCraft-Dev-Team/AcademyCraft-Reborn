package org.academy.api.common.ability;

import net.minecraft.resources.Identifier;
import org.academy.AcademyCraft;
import org.jspecify.annotations.Nullable;

public enum WhiteWingAction {
    SWEEP("wing_sweep", 30, 20), DASH("wing_dash", 60, 80), GUARD("guard_entity", 40, 0);

    public final double cost;
    public final int cooldown;
    private final Identifier id;

    WhiteWingAction(String name, double cost, int cooldown) {
        id = AcademyCraft.academy(name);
        this.cost = cost;
        this.cooldown = cooldown;
    }

    public static @Nullable WhiteWingAction fromId(Identifier id) {
        for (var action : values()) if (action.id.equals(id)) return action;
        return null;
    }

    public Identifier id() {
        return id;
    }
}
