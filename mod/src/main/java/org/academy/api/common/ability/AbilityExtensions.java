package org.academy.api.common.ability;

import net.minecraft.resources.ResourceLocation;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class AbilityExtensions {
    private static final Map<ResourceLocation, Integer> THRESHOLDS = new ConcurrentHashMap<>();
    private static final Set<String> OPTIONS = ConcurrentHashMap.newKeySet();
    private static final Set<String> AUTOMATIC = ConcurrentHashMap.newKeySet();
    private static final Set<String> DESTRUCTIVE = ConcurrentHashMap.newKeySet();

    private AbilityExtensions() {
    }

    public static void registerAdvancement(ResourceLocation category, int level) {
        THRESHOLDS.put(category, level);
    }

    public static Map<ResourceLocation, Integer> advancements() {
        return Map.copyOf(THRESHOLDS);
    }

    public static void registerOption(String option) {
        OPTIONS.add(option);
    }

    public static boolean hasOption(String option) {
        return OPTIONS.contains(option);
    }

    public static void registerAutomaticDamage(ResourceLocation skill) {
        AUTOMATIC.add(skill.toString());
    }

    public static boolean automaticDamage(ResourceLocation skill) {
        return AUTOMATIC.contains(skill.toString());
    }

    public static void registerDestructiveSkill(ResourceLocation skill) {
        DESTRUCTIVE.add(skill.toString());
    }

    public static Set<String> destructiveSkills() {
        return Set.copyOf(DESTRUCTIVE);
    }
}
