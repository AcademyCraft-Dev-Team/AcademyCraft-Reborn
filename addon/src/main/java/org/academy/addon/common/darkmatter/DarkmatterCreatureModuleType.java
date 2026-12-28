package org.academy.addon.common.darkmatter;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

public record DarkmatterCreatureModuleType(
        ResourceLocation id,
        int budgetCost,
        ModuleHandler handler
) {
    public DarkmatterCreatureModuleType(ResourceLocation id, int budgetCost, @Nullable ModuleHandler handler) {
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
        ModuleHandler NONE = (unused, unused2, unused3) -> {
        };

        void tick(Mob creature,
                  ServerPlayer owner,
                  float valueMultiplier);
    }
}
