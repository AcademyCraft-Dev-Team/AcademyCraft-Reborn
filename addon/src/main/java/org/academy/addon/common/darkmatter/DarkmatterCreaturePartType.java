package org.academy.addon.common.darkmatter;

import net.minecraft.resources.ResourceLocation;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

public record DarkmatterCreaturePartType(
        ResourceLocation id,
        BodySlot slot,
        int clientModelId,
        StatProcessor statProcessor
) {
    public DarkmatterCreaturePartType(ResourceLocation id, BodySlot slot, int clientModelId,
                                      @Nullable StatProcessor statProcessor) {
        this.id = Objects.requireNonNull(id, "id");
        this.slot = Objects.requireNonNull(slot, "slot");
        this.statProcessor = statProcessor == null ? StatProcessor.NONE : statProcessor;
        if (clientModelId < 0) throw new IllegalArgumentException("clientModelId must be non-negative");
        this.clientModelId = clientModelId;
    }

    public String translationKey() {
        return "darkmatter_creature.part." + id.getNamespace() + "." + id.getPath();
    }

    public String descriptionTranslationKey() {
        return translationKey() + ".desc";
    }

    public enum BodySlot {
        HEAD,
        TORSO,
        LIMBS,
        ADDITIONAL
    }

    @FunctionalInterface
    public interface StatProcessor {
        StatProcessor NONE = (unused, unused2, unused3) -> {
        };

        void apply(MutableStats stats, float alphaPower, float betaPower);
    }

    public static final class MutableStats {
        public double maxHealth;
        public double attackDamage;
        public double armor;
        public double movementSpeed;
        public double followRange;

        public MutableStats(double maxHealth, double attackDamage, double armor,
                            double movementSpeed, double followRange) {
            this.maxHealth = maxHealth;
            this.attackDamage = attackDamage;
            this.armor = armor;
            this.movementSpeed = movementSpeed;
            this.followRange = followRange;
        }
    }
}
