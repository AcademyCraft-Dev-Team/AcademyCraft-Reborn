package org.academy.addon.common.darkmatter;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

public record DarkmatterCreatureModuleType(
        Identifier id,
        int budgetCost,
        ModuleHandler handler
) {
    public DarkmatterCreatureModuleType(Identifier id, int budgetCost, @Nullable ModuleHandler handler) {
        this.id = Objects.requireNonNull(id, "id");
        if (budgetCost < 0) throw new IllegalArgumentException("budgetCost must be non-negative");
        this.budgetCost = budgetCost;
        this.handler = handler == null ? ModuleHandler.NONE : handler;
    }

    public String translationKey() {
        return "darkmatter_creature.module." + id.getNamespace() + "." + id.getPath();
    }

    public String descriptionTranslationKey() {
        return translationKey() + ".desc";
    }

    @FunctionalInterface
    public interface ModuleHandler {
        ModuleHandler NONE = (_, _, _) -> {
        };

        void tick(Mob creature,
                  ServerPlayer owner,
                  float valueMultiplier);
    }
}
