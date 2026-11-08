package org.academy.api.common.ability;

import net.minecraft.resources.Identifier;
import org.academy.AcademyCraft;
import org.jspecify.annotations.Nullable;

/** Bounded white-wing intents shared by input, NPC controllers and precision programs. */
public enum WhiteWingAction {
    SWEEP("wing_sweep", 30, 20), DASH("wing_dash", 60, 80), GUARD("guard_entity", 40, 200);

    private final Identifier id;
    public final double cost;
    public final int cooldown;

    WhiteWingAction(String name, double cost, int cooldown) {
        id = AcademyCraft.academy(name);
        this.cost = cost;
        this.cooldown = cooldown;
    }

    public Identifier id() { return id; }

    public static @Nullable WhiteWingAction fromId(Identifier id) {
        for (var action : values()) if (action.id.equals(id)) return action;
        return null;
    }
}
