package org.academy.internal.common.ability.mentalout.control;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ambient.AmbientCreature;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.golem.AbstractGolem;
import net.minecraft.world.entity.animal.fish.WaterAnimal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import org.academy.api.server.ability.AbilitySystemServer;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.Set;

public final class MentaloutControlCost {
    private static final double BASE_MAX_HEALTH_THRESHOLD = 10.0;
    private static final double THRESHOLD_GROWTH = 4.0;
    private static final float BASE_COST_MULTIPLIER = 0.5f;
    private static final double LOG_COST_SLOPE = 1.5;
    private static final float MAX_COST_MULTIPLIER = 16.0f;
    private static final float MAX_SINGLE_ENTITY_CP_RATIO = 0.30f;

    private static final Set<Class<?>> GENERIC_SUPERCLASSES = Set.of(
            Object.class,
            LivingEntity.class,
            Mob.class,
            PathfinderMob.class,
            Monster.class,
            Animal.class,
            AgeableMob.class,
            TamableAnimal.class,
            WaterAnimal.class,
            AmbientCreature.class,
            AbstractGolem.class,
            Player.class
    );

    private MentaloutControlCost() {
    }

    public static float multiplier(ServerPlayer controller, LivingEntity subject) {
        var abilityStrength = AbilitySystemServer.getSystem(controller)
                .getPlayerAbilityPowerMultiplier(controller.getUUID());
        float base = multiplierFor(subject.getMaxHealth(), abilityStrength);
        var roster = MentaloutControlContext.subjects(controller);
        int familyCount = countFamilyMembers(subject, roster);
        return base * familyDiscount(familyCount);
    }

    public static float multiplier(ServerPlayer controller, LivingEntity subject,
                                   Collection<? extends LivingEntity> controlledRoster) {
        var abilityStrength = AbilitySystemServer.getSystem(controller)
                .getPlayerAbilityPowerMultiplier(controller.getUUID());
        float base = multiplierFor(subject.getMaxHealth(), abilityStrength);
        return base * familyDiscount(countFamilyMembers(subject, controlledRoster));
    }

    /**
     * Resolves the highest specific species/family superclass shared by related entities
     * (e.g. Drowned / Husk / ZombieVillager -> Zombie).
     */
    public static Class<?> familyKey(LivingEntity entity) {
        Class<?> current = entity.getClass();
        Class<?> family = current;
        while (current != null && !GENERIC_SUPERCLASSES.contains(current)) {
            family = current;
            current = current.getSuperclass();
        }
        return family;
    }

    public static int countFamilyMembers(LivingEntity subject, @Nullable Collection<? extends LivingEntity> roster) {
        Class<?> key = familyKey(subject);
        int count = 0;
        boolean includesSubject = false;
        if (roster != null) {
            for (var member : roster) {
                if (member == null) continue;
                if (member == subject || member.getUUID().equals(subject.getUUID())) {
                    includesSubject = true;
                }
                if (familyKey(member).equals(key)) {
                    count++;
                }
            }
        }
        if (!includesSubject) count++;
        return Math.max(1, count);
    }

    /**
     * Decreasing per-entity cost multiplier when controlling multiple entities sharing a species family:
     * 1 -> 1.0, 2 -> 0.8, 3 -> 0.6, 4 -> 0.45, 5 -> 0.35, 6+ -> down to 0.20 floor.
     */
    public static float familyDiscount(int count) {
        if (count <= 1) return 1.0f;
        return switch (count) {
            case 2 -> 0.8f;
            case 3 -> 0.6f;
            case 4 -> 0.45f;
            case 5 -> 0.35f;
            default -> Math.max(0.20f, 1.0f / (1.0f + 0.5f * (count - 1)));
        };
    }

    public static float capSingleEntityCost(ServerPlayer controller, float rawCost) {
        if (!Float.isFinite(rawCost) || rawCost <= 0.0f) return 0.0f;
        var system = AbilitySystemServer.getSystem(controller);
        if (system == null) return rawCost;
        float maxCp = system.getPlayerMaxCP(controller.getUUID());
        if (!Float.isFinite(maxCp) || maxCp <= 0.0f) return rawCost;
        return Math.min(rawCost, maxCp * MAX_SINGLE_ENTITY_CP_RATIO);
    }

    static float multiplierFor(float maxHealth, float abilityStrength) {
        var safeHealth = Float.isFinite(maxHealth) ? Math.max(0.0, maxHealth) : Double.POSITIVE_INFINITY;
        var safeStrength = Float.isFinite(abilityStrength) && abilityStrength > 0.0f
                ? abilityStrength
                : 1.0f;
        var threshold = BASE_MAX_HEALTH_THRESHOLD * safeStrength;
        if (safeHealth <= threshold) return BASE_COST_MULTIPLIER;
        if (!Double.isFinite(safeHealth)) return MAX_COST_MULTIPLIER;
        double steps = Math.log(safeHealth / threshold) / Math.log(THRESHOLD_GROWTH);
        double scaled = BASE_COST_MULTIPLIER + LOG_COST_SLOPE * steps;
        return (float) Math.min(MAX_COST_MULTIPLIER, Math.max(BASE_COST_MULTIPLIER, scaled));
    }
}
