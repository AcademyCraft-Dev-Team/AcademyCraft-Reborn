package org.academy.addon.common.darkmatter;

import org.jspecify.annotations.Nullable;

import java.util.Set;

public record DarkmatterModifierType(
        String id,
        int maxLevel,
        int pointCost,
        int requiredAbilityLevel,
        Set<DarkmatterShape> compatibleShapes,
        Set<String> conflicts
) {
    public DarkmatterModifierType {
        maxLevel = Math.max(1, maxLevel);
        pointCost = Math.max(1, pointCost);
        requiredAbilityLevel = Math.clamp(requiredAbilityLevel, 1, 5);
        compatibleShapes = Set.copyOf(compatibleShapes);
        conflicts = Set.copyOf(conflicts);
    }

    public DarkmatterModifierType(String id, int maxLevel, int pointCost,
                                  Set<DarkmatterShape> compatibleShapes,
                                  Set<String> conflicts) {
        this(id, maxLevel, pointCost, 1, compatibleShapes, conflicts);
    }

    public boolean supports(@Nullable DarkmatterShape shape) {
        return compatibleShapes.contains(shape);
    }

    public boolean isUnlockedAt(int abilityLevel) {
        return abilityLevel >= requiredAbilityLevel;
    }

    public String nameKey() {
        return "modifier.academy.darkmatter_shaping." + id;
    }

    public String descriptionKey() {
        return nameKey() + ".description";
    }
}
